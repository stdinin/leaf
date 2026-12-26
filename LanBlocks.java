package studio.leaf.reader;

import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;

/** Full duplex over one authenticated TLS socket. Only complete SHA-256 checked blocks survive cancellation. */
final class LanBlocks {
    static final int MAGIC=0x4c423034, MAX=512*1024, MIN=128*1024, LIMIT=65537;
    static final int[] GEAR=new int[256];
    static {Random r=new Random(712894);for(int i=0;i<256;i++)GEAR[i]=r.nextInt();}
    static final class Block {
        final int length;
        final long offset;
        final byte[] digest;
        final String key;
        Block(long at,int size,byte[] hash){
            offset=at;length=size;digest=hash;
            key=Base64.getUrlEncoder().withoutPadding().encodeToString(hash);
        }
    }
    final LanSync task;
    final File cache,src;
    final DataInputStream in;
    final DataOutputStream out;
    final List<Block> mine=new ArrayList<>(),remote=new ArrayList<>();
    final Map<String,Block> have=new HashMap<>();
    volatile long sent,received;
    long up,down,reused,started;
    private long tick,prev;
    private double rate;
    LanBlocks(LanSync job,File dir,File source,DataInputStream input,DataOutputStream output){
        task=job;cache=dir;src=source;in=input;out=output;
    }
    static String size(long n){
        if(n<1024)return n+" B";
        return String.format(Locale.ROOT,"%.1f %s",n<1048576?n/1024.0:n/1048576.0,n<1048576?"KB":"MB");
    }
    void index()throws Exception{
        long total=src.length(),at=0;
        if(total<=0||total>LanSync.MAX_SNAPSHOT)throw new IOException("快照大小异常");
        MessageDigest sha=MessageDigest.getInstance("SHA-256");
        try(InputStream file=new BufferedInputStream(new FileInputStream(src))){
            byte[] bytes=new byte[65536];
            int n,hash=0,len=0;
            // Content-defined cuts let later blocks match even after an earlier article changes.
            while((n=file.read(bytes))!=-1){
                task.checkActive();int from=0;
                for(int i=0;i<n;i++){
                    hash=(hash<<1)+GEAR[bytes[i]&255];
                    if(++len==MAX||(len>=MIN&&(hash&0x3ffff)==0)){
                        sha.update(bytes,from,i-from+1);from=i+1;
                        mine.add(new Block(at,len,sha.digest()));at+=len;len=hash=0;
                    }
                }
                sha.update(bytes,from,n-from);
                task.meter("2/5  比对文件",at+len,total,size(at+len)+" / "+size(total));
            }
            if(len>0)mine.add(new Block(at,len,sha.digest()));
        }
        for(Block b:mine)have.put(b.key,b);
    }
    void announce()throws IOException{
        out.writeInt(MAGIC);out.writeInt(mine.size());
        for(Block b:mine){out.writeInt(b.length);out.write(b.digest);}
        out.flush();
    }
    void readList()throws IOException{
        if(in.readInt()!=MAGIC)throw new IOException("传输协议不一致，请双方使用 0.7.4 或更高兼容版本");
        int count=in.readInt();
        if(count<1||count>LIMIT)throw new IOException("分块数量异常");
        long at=0;
        for(int i=0;i<count;i++){
            int len=in.readInt();byte[] hash=new byte[32];in.readFully(hash);
            if(len<=0||len>MAX||(len<MIN&&i+1<count)||at+len>LanSync.MAX_SNAPSHOT)throw new IOException("分块长度异常");
            remote.add(new Block(at,len,hash));at+=len;
        }
    }
    File part(Block b){return new File(cache,b.key);}
    BitSet needs()throws Exception{
        if(!cache.isDirectory()&&!cache.mkdirs())throw new IOException("无法创建续传目录");
        BitSet need=new BitSet();
        MessageDigest sha=MessageDigest.getInstance("SHA-256");
        Set<String> keep=new HashSet<>();
        int i=0;
        for(Block b:remote){
            task.checkActive();
            Block own=have.get(b.key);
            if(own!=null&&own.length!=b.length)throw new IOException("分块描述不一致");
            boolean found=own!=null;
            File f=part(b);
            if(!found&&f.isFile()&&f.length()==b.length)
                found=MessageDigest.isEqual(sha.digest(Files.readAllBytes(f.toPath())),b.digest);
            if(found)reused+=b.length;
            else if(!keep.contains(b.key)){need.set(i);down+=b.length;}
            keep.add(b.key);
            task.meter("2/5  检查续传记录",++i,remote.size(),"已复用 "+size(reused));
        }
        File[] files=cache.listFiles();
        if(files!=null)for(File f:files)if(!keep.contains(f.getName()))f.delete();
        if(cache.getUsableSpace()<down+(64L<<20))throw new IOException("空间不足，接收还需 "+size(down));
        return need;
    }
    void request(BitSet bits)throws IOException{
        byte[] data=bits.toByteArray();out.writeInt(data.length);out.write(data);out.flush();
    }
    BitSet requested()throws IOException{
        int len=in.readInt();if(len<0||len>(mine.size()+7)/8)throw new IOException("请求长度异常");
        byte[] bytes=new byte[len];in.readFully(bytes);
        BitSet wanted=BitSet.valueOf(bytes);
        if(wanted.length()>mine.size())throw new IOException("请求超出范围");
        for(int i=wanted.nextSetBit(0);i>=0;i=wanted.nextSetBit(i+1))up+=mine.get(i).length;
        return wanted;
    }
    synchronized void show(boolean force){
        long now=System.nanoTime(),done=sent+received,total=up+down;
        if(!force&&now-tick<250000000L)return;
        if(now-tick>150000000L){
            double sample=(done-prev)*1e9/(now-tick);
            rate=rate==0?sample:rate*.65+sample*.35;tick=now;prev=done;
        }
        String eta=rate>0&&total>done?" · 约 "+(long)Math.ceil((total-done)/rate)+" 秒":"";
        task.meter("3/5  双向传输",total==0?1:done,Math.max(total,1),
            "上传 "+size(sent)+" / "+size(up)+"\n下载 "+size(received)+" / "+size(down)+
            "\n已复用 "+size(reused)+" · "+size((long)rate)+"/s"+eta);
    }
    void upload(BitSet wanted)throws Exception{
        try(RandomAccessFile file=new RandomAccessFile(src,"r")){
            byte[] data=new byte[MAX];
            for(int i=wanted.nextSetBit(0);i>=0;i=wanted.nextSetBit(i+1)){
                task.checkActive();Block b=mine.get(i);file.seek(b.offset);file.readFully(data,0,b.length);
                out.write(data,0,b.length);sent+=b.length;show(false);
            }
            out.flush();
        }
    }
    // The socket stays ordered. Verify and persist independent blocks while reading the next.
    int persist(Block block,byte[] data)throws Exception{
        task.checkActive();
        if(!MessageDigest.isEqual(MessageDigest.getInstance("SHA-256").digest(data),block.digest))
            throw new IOException("收到的分块校验失败");
        File tmp=File.createTempFile("partial-",".tmp",cache);
        try{
            try(FileOutputStream f=new FileOutputStream(tmp)){f.write(data);}
            task.checkActive();
            Files.move(tmp.toPath(),part(block).toPath(),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
            return data.length;
        }finally{tmp.delete();}
    }
    void acknowledge(Future<Integer> completed)throws Exception{
        try{received+=completed.get();}
        catch(ExecutionException e){throw new IOException("保存同步分块失败",e.getCause());}
        task.app.savedBlock(received);show(false);
    }
    void download(BitSet wanted)throws Exception{
        if(wanted.isEmpty())return;
        ExecutorService writers=Executors.newFixedThreadPool(3);
        ArrayDeque<Future<Integer>> pending=new ArrayDeque<>();
        try{
            for(int i=wanted.nextSetBit(0);i>=0;i=wanted.nextSetBit(i+1)){
                if(pending.size()==4)acknowledge(pending.remove());
                task.checkActive();
                Block block=remote.get(i);
                byte[] data=new byte[block.length];
                in.readFully(data);
                pending.add(writers.submit(()->persist(block,data)));
            }
            while(!pending.isEmpty())acknowledge(pending.remove());
        }finally{
            writers.shutdownNow();
            boolean interrupted=false;
            while(!writers.isTerminated())try{writers.awaitTermination(1,TimeUnit.SECONDS);}
            catch(InterruptedException e){interrupted=true;}
            if(interrupted)Thread.currentThread().interrupt();
        }
    }
    void transfer(boolean host)throws Exception{
        index();
        task.progress("2/5  等待对方的文件清单");
        if(host){readList();announce();}else{announce();readList();}
        BitSet need=needs(),wanted;
        if(host){wanted=requested();request(need);}else{request(need);wanted=requested();}
        task.progress("3/5  双向传输");started=tick=System.nanoTime();show(true);
        FutureTask<Void> tx=new FutureTask<>(()->{
            try{upload(wanted);return null;}catch(Exception err){task.abortWire();throw err;}
        });
        Thread writer=new Thread(tx,"Leaf-upload");writer.start();
        try{download(need);tx.get();show(true);}
        catch(Exception e){task.abortWire();throw e;}
        finally{writer.join();}
    }
    // Read the verified parts directly as a ZIP stream, without a second on-disk copy.
    InputStream stream()throws IOException{
        return new InputStream(){
            int next,pos,len;
            final byte[] buffer=new byte[MAX];
            final RandomAccessFile local=new RandomAccessFile(src,"r");
            boolean load()throws IOException{
                task.checkActive();
                if(pos<len)return true;
                if(next==remote.size())return false;
                Block b=remote.get(next++),own=have.get(b.key);
                len=b.length;pos=0;
                if(own!=null){local.seek(own.offset);local.readFully(buffer,0,len);}
                else try(DataInputStream file=new DataInputStream(new FileInputStream(part(b)))){file.readFully(buffer,0,len);}
                task.meter("4/5  解包并校验",next,remote.size(),"分块 "+next+" / "+remote.size());
                return true;
            }
            public int read()throws IOException{return load()?buffer[pos++]&255:-1;}
            public int read(byte[] b,int off,int n)throws IOException{
                if(n==0)return 0;
                if(!load())return -1;
                int k=Math.min(n,len-pos);System.arraycopy(buffer,pos,b,off,k);pos+=k;return k;
            }
            public void close()throws IOException{local.close();}
        };
    }
}
