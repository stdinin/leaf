package studio.leaf.reader;

import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.security.KeyStore;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

final class LanWireTest {
    private static final class Side implements LanSync.Exchange {
        final ShelfMergeTest.Shelf shelf;
        final File backups;
        final LanSync.Identity identity;
        final BlockingQueue<String> invitations=new LinkedBlockingQueue<>();
        boolean corrupt;
        long cut,downloaded;
        int meters;
        public File cache(File stage){return new File(backups.getParentFile(),backups.getName()+"-parts");}
        public void savedBlock(long n)throws IOException{
            downloaded=n;if(cut!=0&&n>=cut)throw new IOException("fixture interruption");
        }
        public void meter(String label,long n,long total,String text){
            if(n>total||n<0)throw new AssertionError("progress bounds");
            if(label.startsWith("3/5")&&text.contains("下载"))meters++;
        }

        Side(File root,String name,LanSync.Identity identity)throws Exception{
            shelf=new ShelfMergeTest.Shelf(root,name);
            shelf.add("100","https://example.org/"+name,"<p>"+name+" 独立正文</p>");
            shelf.props.put("marks100","[{\"text\":\""+name+" 标注\"}]");
            backups=new File(root,name+"-backups");
            this.identity=identity;
        }
        @Override public void makeBackup(File out)throws Exception{
            shelf.saveZip(out);
            if(corrupt){
                byte[] zip=Files.readAllBytes(out.toPath());
                Files.write(out.toPath(),Arrays.copyOf(zip,zip.length/3));
            }
        }
        @Override public ShelfMerge.Plan prepare(InputStream received,File stage)throws Exception{
            return ShelfMerge.prepare(Archive.unpack(received,stage),shelf.dir,shelf.props,u->u);
        }
        @Override public void apply(ShelfMerge.Plan plan,File outgoing)throws Exception{
            LanSync.preserveBackup(outgoing,backups);
            plan.apply(shelf::save);
        }
        @Override public void status(String stage,String invitation){
            if(Boolean.getBoolean("leaf.verbose"))System.out.println(shelf.dir.getName()+" "+stage);
            if(invitation!=null)invitations.add(invitation);
        }
        @Override public LanSync.Identity identity(){return identity;}
    }

    private static LanSync.Pair newPair(String invite,InetAddress host)throws Exception{
        // The real UI allows LAN IPv4. This uses loopback for isolated testing.
        LanSync.Pair parsed=LanSync.Pair.parse(invite.replace(host.getHostAddress(),"192.168.1.20"));
        return new LanSync.Pair(host,parsed.port,parsed.token,parsed.pin);
    }
    private static void fail(Future<String> task)throws Exception{
        try{task.get(110,TimeUnit.SECONDS);throw new AssertionError("incomplete exchange committed");}
        catch(ExecutionException expected){}
    }
    public static void main(String[] args)throws Exception{
        KeyStore keys=KeyStore.getInstance("PKCS12");
        char[] password="android".toCharArray();
        try(InputStream in=new FileInputStream(args[0])){keys.load(in,password);}
        LanSync.Identity tls=LanSync.Identity.load(keys,"qa",password);
        ExecutorService workers=Executors.newCachedThreadPool();
        File root=Files.createTempDirectory("leaf-lan-test").toFile();
        InetAddress host=InetAddress.getByAddress(new byte[]{127,0,0,1});
        LanSync running=null;
        try{
            Side a=new Side(root,"one",tls),b=new Side(root,"two",tls);
            for(int i=0;i<3;i++){
                LanSync server=new LanSync(a,new File(root,"server-"+i));
                running=server;
                Future<String> receiver=workers.submit(()->server.run(host,null));
                String code=a.invitations.poll(10,TimeUnit.SECONDS);
                ShelfMergeTest.check(code!=null,"missing invitation");
                LanSync.Pair pair=newPair(code,host);
                if(i==0){
                    byte[] badPin=pair.pin.clone();badPin[0]^=1;
                    LanSync.Pair tampered=new LanSync.Pair(host,pair.port,pair.token,badPin);
                    try{
                        new LanSync(b,new File(root,"wrong-pin")).run(null,tampered);
                        throw new AssertionError("incorrect certificate pin accepted");
                    }catch(javax.net.ssl.SSLException expected){}
                    LanSync.Pair badToken=new LanSync.Pair(host,pair.port,new byte[16],pair.pin);
                    try{
                        new LanSync(b,new File(root,"wrong-token")).run(null,badToken);
                        throw new AssertionError("incorrect token accepted");
                    }catch(IOException expected){}
                    ShelfMergeTest.check(a.shelf.count()==1&&b.shelf.count()==1,"pairing failure changed a shelf");
                }
                b.corrupt=i==2;
                LanSync client=new LanSync(b,new File(root,"client-"+i));
                Future<String> sender=workers.submit(()->client.run(null,pair));
                if(i==2){
                    fail(receiver);
                    fail(sender);
                    ShelfMergeTest.check(a.shelf.count()==2&&b.shelf.count()==2,"truncated snapshot changed a shelf");
                }else{
                    String aReport=receiver.get(12,TimeUnit.SECONDS);
                    String bReport=sender.get(12,TimeUnit.SECONDS);
                    ShelfMergeTest.check(a.shelf.count()==2&&b.shelf.count()==2,aReport+" / "+bReport);
                    ShelfMergeTest.check(aReport.contains("对方")&&bReport.contains("对方"),"peer commit receipt missing");
                    if(i==1)ShelfMergeTest.check(aReport.contains("新增 0 篇，合并 0 篇"),"duplicate after retry");
                    ShelfMergeTest.check(LanSync.backups(a.backups).length==i+1,"host pre-sync snapshot missing");
                    ShelfMergeTest.check(LanSync.backups(b.backups).length==i+1,"client pre-sync snapshot missing");
                }
            }
            LanSync.Identity runtime=LanIdentity.load();
            ShelfMergeTest.check(!Arrays.equals(runtime.pin,LanIdentity.load().pin),"reused certificate");
            lobbyTest(root,runtime,workers,host);
            parallelDownload(root,runtime);
            resume(root,runtime,workers,host);
            System.out.println("PASS TLS certificate pin and pairing token, two-way sync/receipts, durable snapshots, repeated sync and interrupted archive exchange");
        }finally{
            if(running!=null)running.close();
            workers.shutdownNow();
            Archive.deleteTree(root);
        }
    }

    static class Events implements LanLobby.Events {
        final BlockingQueue<Object> data=new LinkedBlockingQueue<>();
        public void found(InetAddress ip,String name){data.offer(name);}
        public void incoming(LanLobby.Request request){data.offer(request);}
        public void ready(LanSync.Pair peer,Socket socket){data.offer(peer);data.offer(socket);}
        public void error(String msg){data.offer(msg);}
        Object take()throws Exception{
            Object obj=data.poll(7,TimeUnit.SECONDS);
            if(obj==null)throw new AssertionError("no lobby response");return obj;
        }
    }
    static void lobbyTest(File root,LanSync.Identity tls,ExecutorService pool,InetAddress host)throws Exception{
        Events first=new Events(),second=new Events();
        InetAddress two=InetAddress.getByName("127.0.0.2");
        try(LanLobby one=new LanLobby("Xiaomi phone",Collections.singletonList(host),first);
            LanLobby other=new LanLobby("Pad",Collections.singletonList(two),second)){
            one.start();other.start();
            ShelfMergeTest.check(one.listening.await(4,TimeUnit.SECONDS)&&other.listening.await(4,TimeUnit.SECONDS),"listeners unavailable");
            try(DatagramSocket sender=new DatagramSocket()){
                byte[] msg=one.beacon();
                sender.send(new DatagramPacket(msg,msg.length,two,LanLobby.PORT));
            }
            ShelfMergeTest.check("Xiaomi phone".equals(second.take()),"discovery message");
            other.request(host);
            LanLobby.Request denied=(LanLobby.Request)first.take();
            denied.respond("");
            ShelfMergeTest.check(second.take().toString().contains("未接受"),"denial");
            other.request(host);
            LanLobby.Request accepted=(LanLobby.Request)first.take();
            Side a=new Side(root,"phone",tls),b=new Side(root,"tablet",tls);
            LanSync server=new LanSync(a,new File(root,"lobby-host"));
            server.channel=accepted.socket;
            Future<String> receive=pool.submit(()->server.run(accepted.local(),null));
            accepted.respond(a.invitations.poll(5,TimeUnit.SECONDS));
            LanSync.Pair offer=(LanSync.Pair)second.take();
            LanSync client=new LanSync(b,new File(root,"lobby-client"));
            client.channel=(Socket)second.take();
            one.close();other.close();
            String report=client.run(null,offer);
            ShelfMergeTest.check(report.contains("对方")&&receive.get(5,TimeUnit.SECONDS).contains("对方")&&a.shelf.count()==2&&b.shelf.count()==2,"no-code sync");
            for(String bad:new String[]{"8.8.8.8","localhost","192.168.0.400","0.0.0.0","224.0.0.1"}){
                try{LanSync.privateAddress(bad);throw new AssertionError("accepted "+bad);}catch(IOException expected){}
            }
            System.out.println("PASS UDP device advertisement, TCP reject/accept, no-code TLS exchange, invalid IP restrictions");
        }
    }

    // A failed worker must stop ordered progress, even when later writes have already finished.
    static void parallelDownload(File root,LanSync.Identity tls)throws Exception{
        Side side=new Side(root,"parallel",tls);
        File cache=side.cache(null);
        LanSync job=new LanSync(side,new File(root,"parallel-job"));
        List<LanBlocks.Block> blocks=new ArrayList<>();
        byte[][] data=new byte[9][];
        Random random=new Random(912);
        long total=0;
        for(int i=0;i<data.length;i++){
            data[i]=new byte[i%2==0?LanBlocks.MAX:LanBlocks.MIN];
            random.nextBytes(data[i]);
            blocks.add(new LanBlocks.Block(total,data[i].length,
                java.security.MessageDigest.getInstance("SHA-256").digest(data[i])));
            total+=data[i].length;
        }
        for(int pass=0;pass<2;pass++){
            ByteArrayOutputStream wire=new ByteArrayOutputStream();
            LanBlocks rx=new LanBlocks(job,cache,null,null,null);
            rx.remote.addAll(blocks);
            BitSet need=rx.needs();
            if(pass==1)ShelfMergeTest.check(!need.get(0)&&need.get(1),"retry did not isolate invalid block");
            for(int i=need.nextSetBit(0);i>=0;i=need.nextSetBit(i+1))wire.write(data[i]);
            byte[] bytes=wire.toByteArray();
            if(pass==0)bytes[data[0].length]^=1;
            LanBlocks reader=new LanBlocks(job,cache,null,new DataInputStream(new ByteArrayInputStream(bytes)),null);
            reader.remote.addAll(blocks);
            reader.down=bytes.length;
            if(pass==0){
                try{reader.download(need);throw new AssertionError("accepted damaged wire block");}
                catch(IOException expected){}
                ShelfMergeTest.check(side.downloaded==data[0].length,"progress crossed failed block");
                ShelfMergeTest.check(!reader.part(blocks.get(1)).exists(),"damaged block persisted");
            }else{
                reader.download(need);
                ShelfMergeTest.check(reader.received+rx.reused==total,"retry byte accounting");
            }
            int saved=0;
            for(int i=0;i<data.length;i++){
                File part=reader.part(blocks.get(i));
                if(pass==0&&!part.exists())continue;
                ShelfMergeTest.check(Arrays.equals(data[i],Files.readAllBytes(part.toPath())),"wrong cache bytes "+i);
                saved++;
            }
            ShelfMergeTest.check(cache.list().length==saved,"temporary file left behind");
        }
        System.out.println("PASS parallel block failure, ordered progress, cleanup and cache retry");
    }

    static void resume(File root,LanSync.Identity tls,ExecutorService pool,InetAddress host)throws Exception{
        Side a=new Side(root,"source",tls),b=new Side(root,"target",tls);
        byte[] image=new byte[2*1024*1024],other=new byte[768*1024];
        new Random(21).nextBytes(image);new Random(19).nextBytes(other);
        Files.write(new File(a.shelf.dir,"100/i0").toPath(),image);
        Files.write(new File(b.shelf.dir,"100/i0").toPath(),other);
        b.cut=800000;
        long saved=0;
        for(int round=0;round<2;round++){
            Side receiver=round==0?a:b,sender=round==0?b:a;
            try(ServerSocket listening=new ServerSocket(0,1,host);
                Socket c=new Socket(host,listening.getLocalPort());Socket h=listening.accept()){
                LanSync server=new LanSync(receiver,new File(root,"host"+round));server.channel=h;
                LanSync client=new LanSync(sender,new File(root,"client"+round));client.channel=c;
                Future<String> r=pool.submit(()->server.run(host,null));
                LanSync.Pair offer=LanSync.Pair.parse(receiver.invitations.poll(20,TimeUnit.SECONDS),host);
                Future<String> t=pool.submit(()->client.run(null,offer));
                if(round==0){
                    fail(t);fail(r);
                    ShelfMergeTest.check(a.shelf.count()==1&&b.shelf.count()==1,"interrupted merge");
                    File[] parts=b.cache(null).listFiles();
                    ShelfMergeTest.check(parts!=null&&parts.length>=2,"missing parts");
                    saved=b.downloaded;
                    byte[] bytes=Files.readAllBytes(parts[0].toPath());bytes[0]^=1;
                    Files.write(parts[0].toPath(),bytes);saved-=bytes.length;
                    b.cut=0;b.downloaded=0;
                    a.shelf.props.put("summary100","interrupted then edited");
                }else{
                    String result=r.get(110,TimeUnit.SECONDS);t.get(110,TimeUnit.SECONDS);
                    ShelfMergeTest.check(b.downloaded>0&&b.downloaded<image.length-100000&&b.meters>=2,"resume did not save traffic");
                    ShelfMergeTest.check(!b.cache(null).exists()&&!a.cache(null).exists(),"successful cache cleanup");
                    boolean match=false;
                    for(File dir:b.shelf.dir.listFiles())if(Arrays.equals(image,Files.readAllBytes(new File(dir,"i0").toPath())))match=true;
                    ShelfMergeTest.check(match&&a.shelf.count()==2&&b.shelf.count()==2,"lost attachment");
                    System.out.println("PASS interrupted duplex, swapped roles, corrupt block redownload, changed notes, progress, cleanup. Valid retained bytes="+saved+" received="+b.downloaded+" "+result);
                }
            }
        }
    }
}
