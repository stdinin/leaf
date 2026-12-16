package studio.leaf.reader;

import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.security.*;
import java.security.cert.*;
import java.util.*;
import javax.net.ssl.*;

/** One foreground LAN session with a pinned TLS certificate and a single-use pairing token. */
final class LanSync {
    static final int HELLO=0x4c535934,READY=1;
    static final long MAX_SNAPSHOT=8L<<30;
    private static final long PAIR_MS=180000;
    private static final SecureRandom RANDOM=new SecureRandom();

    interface Exchange {
        void makeBackup(File target)throws Exception;
        ShelfMerge.Plan prepare(InputStream received,File staged)throws Exception;
        void apply(ShelfMerge.Plan plan,File preSync)throws Exception;
        void status(String message,String pairingCode);
        default void meter(String label,long done,long total,String detail){}
        default void savedBlock(long bytes)throws IOException{}
        default File cache(File stage){return new File(stage.getParentFile(),stage.getName()+"-resume");}
        Identity identity()throws Exception;
    }

    static final class Identity {
        final SSLContext tls;
        final byte[] pin;
        Identity(SSLContext tls,byte[] pin){this.tls=tls;this.pin=pin;}
        static Identity load(KeyStore store,String alias,char[] password)throws GeneralSecurityException{
            KeyManagerFactory factory=KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
            factory.init(store,password);
            SSLContext tls=SSLContext.getInstance("TLS");
            tls.init(factory.getKeyManagers(),null,RANDOM);
            return new Identity(tls,fingerprint((X509Certificate)store.getCertificate(alias)));
        }
    }

    static final class Pair {
        final InetAddress address;
        final int port;
        final byte[] token,pin;
        Pair(InetAddress address,int port,byte[] token,byte[] pin){
            this.address=address;this.port=port;this.token=token;this.pin=pin;
        }
        String encode(){
            Base64.Encoder base=Base64.getUrlEncoder().withoutPadding();
            return "leaf1:"+address.getHostAddress()+":"+port+":"+base.encodeToString(token)+":"+base.encodeToString(pin);
        }
        static Pair parse(String raw)throws IOException{return parse(raw,null);}
        static Pair parse(String raw,InetAddress connected)throws IOException{
            String[] fields=raw.trim().split(":",-1);
            if(fields.length!=5||!fields[0].equals("leaf1"))throw new IOException("配对码格式不正确");
            try{
                InetAddress ip=connected==null?privateAddress(fields[1]):connected;
                if(!ip.getHostAddress().equals(fields[1]))throw new IOException("设备地址变化");
                int port=Integer.parseInt(fields[2]);
                byte[] token=Base64.getUrlDecoder().decode(fields[3]);
                byte[] pin=Base64.getUrlDecoder().decode(fields[4]);
                if(port<1||port>65535||token.length!=16||pin.length!=32)
                    throw new IllegalArgumentException();
                return new Pair(ip,port,token,pin);
            }catch(IllegalArgumentException ex){throw new IOException("配对码格式不正确");}
        }
    }

    final Exchange app;
    private final File stage;
    private volatile boolean cancelled,applying,manualStop;
    Socket channel;
    String phase="建立连接";
    String session="";
    String failure(Exception error){
        if(manualStop)return "已停止同步";
        Throwable cause=error;
        for(int i=0;i<6&&cause.getCause()!=null&&cause.getCause()!=cause;i++)cause=cause.getCause();
        String detail=String.valueOf(cause.getMessage()).replaceAll("[\\r\\n]+"," ");
        if(detail.length()>240)detail=detail.substring(0,240);
        String help=error instanceof SocketTimeoutException?"连接超时，请保持双方在前台":
            error instanceof SSLException?"加密连接中断，请检查另一端的同步结果":
            error instanceof EOFException?"对方提前关闭了连接":"同步未完成";
        return help+"\n"+phase+(session.isEmpty()?"":" · "+session)+"\n"+cause.getClass().getSimpleName()+
            ("null".equals(detail)?"":" · "+detail);
    }
    long lastUpdate;
    String lastLabel="";
    void meter(String label,long done,long total,String detail){
        long now=System.nanoTime();
        if(done<total&&label.equals(lastLabel)&&now-lastUpdate<200000000L)return;
        lastLabel=label;lastUpdate=now;phase=label;
        app.meter(label,done,total,detail);
    }
    void abortWire(){closeQuietly(channel);closeQuietly(socket);}
    void progress(String message){
        phase=message;
        app.status(message,null);
    }
    boolean wasStopped(){return manualStop;}
    private volatile SSLServerSocket listener;
    private volatile Socket socket;

    LanSync(Exchange app,File stage){this.app=app;this.stage=stage;}

    boolean isApplying(){return applying;}

    void close(){manualStop=true;shutdown();}
    private void shutdown(){
        cancelled=true;
        closeQuietly(channel);
        closeQuietly(listener);
        closeQuietly(socket);
    }

    String run(InetAddress host,Pair peer)throws Exception{
        if(!stage.mkdir())throw new IOException("无法建立同步暂存目录");
        boolean receivingHost=host!=null;
        try{
            try(SSLSocket connection=channel!=null?upgrade(host,peer):receivingHost?accept(host):connect(peer);
                DataInputStream in=new DataInputStream(new BufferedInputStream(connection.getInputStream()));
                DataOutputStream out=new DataOutputStream(new BufferedOutputStream(connection.getOutputStream()))){
                connection.setSoTimeout(300000);
                checkActive();
                File outgoing=new File(stage,"outgoing.zip");
                progress("1/5  准备书架快照");
                app.makeBackup(outgoing);
                checkActive();
                LanBlocks blocks=new LanBlocks(this,app.cache(stage),outgoing,in,out);
                blocks.transfer(receivingHost);
                checkActive();
                progress("4/5  校验书架");
                ShelfMerge.Plan plan;
                try(InputStream received=blocks.stream()){
                    plan=app.prepare(received,new File(stage,"staged"));
                }
                progress("4/5  等待对方校验完成");
                if(receivingHost){
                    out.writeByte(READY);out.flush();
                    requireReady(in);
                }else{
                    requireReady(in);
                    out.writeByte(READY);out.flush();
                }
                checkActive();
                applying=true;
                progress("5/5  保存备份并合并书架");
                app.apply(plan,outgoing);
                String local=plan.report();
                progress("5/5  等待对方确认");
                Archive.deleteTree(blocks.cache);
                try{
                    out.writeUTF(local);out.flush();
                    return "本机"+local+"\n对方"+in.readUTF()+"\n上传 "+LanBlocks.size(blocks.sent)+"，下载 "+LanBlocks.size(blocks.received)+"，复用 "+LanBlocks.size(blocks.reused);
                }catch(IOException e){return "本机"+local+"\n对方结果待确认，可重新同步";}
            }
        }finally{
            shutdown();
            Archive.deleteTree(stage);
        }
    }

    void checkActive()throws InterruptedIOException{
        if(cancelled||Thread.currentThread().isInterrupted())throw new InterruptedIOException("同步已停止");
    }

    private static void requireReady(DataInputStream in)throws IOException{
        if(in.readUnsignedByte()!=READY)throw new IOException("对方未完成校验");
    }

    // Keep the socket the user accepted. No second connection or random inbound port.
    private SSLSocket upgrade(InetAddress host,Pair peer)throws Exception{
        checkActive();
        progress(host==null?"发起端 · 准备证书校验":"接收端 · 创建临时证书");
        SSLContext context;
        if(host!=null){
            Identity identity=app.identity();
            context=identity.tls;
            byte[] nonce=new byte[16];RANDOM.nextBytes(nonce);
            peer=new Pair(host,channel.getLocalPort(),nonce,identity.pin);
            app.status("等待安全连接",peer.encode());
        }else context=pinnedClient(peer.pin);
        progress(host==null?"发起端 · TLS 握手":"接收端 · TLS 握手");
        SSLSocket secure=(SSLSocket)context.getSocketFactory().createSocket(channel,
            channel.getInetAddress().getHostAddress(),channel.getPort(),true);
        socket=secure;
        secure.setUseClientMode(host==null);
        secure.setEnabledProtocols(protocols(secure.getSupportedProtocols()));
        secure.setSoTimeout(20000);
        secure.startHandshake();
        session=secure.getSession().getProtocol();
        progress("校验本次连接");
        DataInputStream input=new DataInputStream(secure.getInputStream());
        DataOutputStream output=new DataOutputStream(secure.getOutputStream());
        if(host==null){
            output.writeInt(HELLO);output.write(peer.token);output.flush();
            if(input.readInt()!=HELLO)throw new IOException("连接校验失败，请确认两端均为 0.7.4 兼容版");
        }else{
            byte[] proof=new byte[16];
            if(input.readInt()!=HELLO)throw new IOException("同步协议不一致，请将两端更新到 0.7.4");
            input.readFully(proof);
            if(!MessageDigest.isEqual(proof,peer.token))throw new IOException("连接校验失败，请确认两端均为 0.7.4 兼容版");
            output.writeInt(HELLO);output.flush();
        }
        return secure;
    }

    private SSLSocket accept(InetAddress address)throws Exception{
        Identity identity=app.identity();
        byte[] token=new byte[16];RANDOM.nextBytes(token);
        try(SSLServerSocket server=(SSLServerSocket)identity.tls.getServerSocketFactory().createServerSocket()){
            server.setEnabledProtocols(protocols(server.getSupportedProtocols()));
            listener=server;
            checkActive();
            server.bind(new InetSocketAddress(address,0));
            Pair pairing=new Pair(address,server.getLocalPort(),token,identity.pin);
            app.status("等待另一台设备连接 · 3 分钟内有效",pairing.encode());
            long deadline=(System.nanoTime()/1_000_000L)+PAIR_MS;
            while(!cancelled){
                long left=deadline-(System.nanoTime()/1_000_000L);
                if(left<=0)throw new SocketTimeoutException("等待连接超时");
                server.setSoTimeout((int)left);
                SSLSocket other=(SSLSocket)server.accept();
                socket=other;
                try{
                    checkActive();
                    other.setSoTimeout((int)Math.min(8000,left));
                    other.startHandshake();
                    DataInputStream input=new DataInputStream(other.getInputStream());
                    byte[] entered=new byte[token.length];
                    if(input.readInt()!=HELLO)throw new IOException("协议同步协议不一致，请将两端更新到 0.7.4");
                    input.readFully(entered);
                    if(!MessageDigest.isEqual(token,entered))throw new IOException("连接校验失败，请确认两端均为 0.7.4 兼容版");
                    DataOutputStream output=new DataOutputStream(other.getOutputStream());
                    output.writeInt(HELLO);output.flush();
                    app.status("连接成功",null);
                    return other;
                }catch(IOException badPairing){closeQuietly(other);}
            }
            throw new InterruptedIOException("同步已停止");
        }
    }

    private SSLSocket connect(Pair peer)throws Exception{
        SSLSocket client=(SSLSocket)pinnedClient(peer.pin).getSocketFactory().createSocket();
        socket=client;
        client.setEnabledProtocols(protocols(client.getSupportedProtocols()));
        checkActive();
        client.connect(new InetSocketAddress(peer.address,peer.port),8000);
        client.setSoTimeout(8000);
        client.startHandshake();
        DataOutputStream out=new DataOutputStream(client.getOutputStream());
        out.writeInt(HELLO);out.write(peer.token);out.flush();
        if(new DataInputStream(client.getInputStream()).readInt()!=HELLO)
            throw new IOException("连接校验失败，请确认两端均为 0.7.4 兼容版");
        return client;
    }

    private static String[] protocols(String[] available){
        return Arrays.stream(available).filter(v->v.equals("TLSv1.2")||v.equals("TLSv1.3")).toArray(String[]::new);
    }

    private static SSLContext pinnedClient(byte[] pin)throws GeneralSecurityException{
        X509TrustManager trust=new X509TrustManager(){
            @Override public void checkServerTrusted(X509Certificate[] chain,String authType)throws CertificateException{
                if(chain==null||chain.length==0)throw new CertificateException("没有服务端证书");
                try{
                    if(!MessageDigest.isEqual(pin,fingerprint(chain[0])))
                        throw new CertificateException("配对证书不匹配");
                }catch(GeneralSecurityException error){throw new CertificateException(error);}
            }
            @Override public void checkClientTrusted(X509Certificate[] chain,String authType)throws CertificateException{
                throw new CertificateException("客户端不使用证书");
            }
            @Override public X509Certificate[] getAcceptedIssuers(){return new X509Certificate[0];}
        };
        SSLContext context=SSLContext.getInstance("TLS");
        context.init(null,new TrustManager[]{trust},RANDOM);
        return context;
    }

    private static byte[] fingerprint(X509Certificate certificate)throws GeneralSecurityException{
        return MessageDigest.getInstance("SHA-256").digest(certificate.getEncoded());
    }

    static boolean localPeer(InetAddress ip){
        if(!(ip instanceof Inet4Address)||ip.isAnyLocalAddress()||ip.isLoopbackAddress()||ip.isMulticastAddress())return false;
        byte[] b=ip.getAddress();
        return ip.isSiteLocalAddress()||ip.isLinkLocalAddress()||((b[0]&255)==100&&(b[1]&192)==64);
    }

    static List<InetAddress> localAddresses()throws SocketException{
        ArrayList<InetAddress> preferred=new ArrayList<>(),other=new ArrayList<>();
        Enumeration<NetworkInterface> interfaces=NetworkInterface.getNetworkInterfaces();
        while(interfaces!=null&&interfaces.hasMoreElements()){
            NetworkInterface adapter=interfaces.nextElement();
            if(adapter.getName().matches("(?i)(lo|rmnet|ccmni|pdp|tun|tap|vpn|wg|ppp).*"))continue;
            List<InetAddress> target=adapter.getName().matches("(?i)(wlan|wifi|ap|eth|swlan|bridge).*")?preferred:other;
            for(InetAddress ip:Collections.list(adapter.getInetAddresses())){
                if(ip instanceof Inet4Address&&localPeer(ip)&&!target.contains(ip))target.add(ip);
            }
        }
        preferred.addAll(other);
        return preferred;
    }

    static InetAddress privateAddress(String text)throws IOException{
        String[] octets=text.split("\\.",-1);
        if(octets.length!=4)throw new IOException("配对码缺少有效的局域网地址");
        byte[] bytes=new byte[4];
        for(int i=0;i<4;i++){
            if(!octets[i].matches("[0-9]{1,3}"))throw new IOException("局域网地址格式异常");
            int value=Integer.parseInt(octets[i]);
            if(value>255)throw new IOException("局域网地址格式异常");
            bytes[i]=(byte)value;
        }
        InetAddress ip=InetAddress.getByAddress(bytes);
        if(!localPeer(ip))throw new IOException("仅支持局域网地址");
        return ip;
    }

    static void preserveBackup(File archive,File dir)throws IOException{
        if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("无法建立同步备份目录");
        try(RandomAccessFile file=new RandomAccessFile(archive,"rw")){file.getFD().sync();}
        File target=new File(dir,"Leaf-before-"+System.currentTimeMillis()+"-"+UUID.randomUUID()+".zip");
        Files.move(archive.toPath(),target.toPath(),StandardCopyOption.ATOMIC_MOVE);
        File[] backups=backups(dir);
        for(int i=2;i<backups.length;i++)backups[i].delete();
    }

    static File[] backups(File dir){
        File[] files=dir.listFiles(f->f.isFile()&&f.getName().matches("Leaf-before-[0-9]+-[a-f0-9-]+\\.zip"));
        if(files==null)return new File[0];
        Arrays.sort(files,Comparator.comparing(File::getName).reversed());
        return files;
    }

    private static void closeQuietly(Closeable c){
        if(c!=null)try{c.close();}catch(IOException ignored){}
    }
}
