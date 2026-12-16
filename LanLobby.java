package studio.leaf.reader;

import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;

/** Short-lived discovery and request channel. No article data travels over it. */
final class LanLobby implements Closeable {
    static final int PORT=39871, MAGIC=0x4c464c32;
    static final String GROUP="239.255.76.71";
    interface Events {
        void found(InetAddress address,String name);
        void incoming(Request request);
        void ready(LanSync.Pair peer,Socket channel);
        void error(String message);
    }
    static final class Request implements Closeable {
        final Socket socket;
        final InetAddress address;
        final String name;
        Request(Socket s,String name){socket=s;address=s.getInetAddress();this.name=name;}
        InetAddress local(){return socket.getLocalAddress();}
        void respond(String invite)throws IOException{
            DataOutputStream out=new DataOutputStream(socket.getOutputStream());
            out.writeUTF(invite);out.flush();
            if(invite.isEmpty())close();
        }
        public void close(){try{socket.close();}catch(IOException ignored){}}
    }
    private final String name;
    private final List<InetAddress> local;
    private final Events ui;
    private final ExecutorService pool=Executors.newFixedThreadPool(4);
    private final long id=new java.security.SecureRandom().nextLong();
    private volatile ServerSocket server;
    private volatile MulticastSocket udp;
    private volatile Socket outgoing;
    private volatile boolean closed;
    private final boolean testing;
    LanLobby(String device,List<InetAddress> ips,Events ui){
        this.name=clean(device);this.local=ips;this.ui=ui;
        testing=ips.size()==1&&ips.get(0).isLoopbackAddress();
    }
    static String clean(String s){
        String label=s.replaceAll("[^\\p{L}\\p{N} ._+-]","").trim();
        return label.isEmpty()?"Android":label.substring(0,Math.min(40,label.length()));
    }
    boolean allowed(InetAddress ip){
        return testing?ip.isLoopbackAddress():LanSync.localPeer(ip)&&!local.contains(ip);
    }
    final CountDownLatch listening=new CountDownLatch(2);
    void start(){
        pool.execute(this::listen);
        pool.execute(this::discover);
    }
    void listen(){
        try(ServerSocket s=new ServerSocket()){
            server=s;if(closed)return;
            s.setReuseAddress(true);s.bind(new InetSocketAddress(testing?local.get(0):null,PORT),4);listening.countDown();
            while(!closed){
                Socket sock=s.accept();
                try{
                    if(!allowed(sock.getInetAddress()))throw new IOException();
                    sock.setSoTimeout(2500);
                    DataInputStream in=new DataInputStream(sock.getInputStream());
                    if(in.readInt()!=MAGIC)throw new IOException();
                    String model=clean(in.readUTF());
                    if(closed)throw new IOException();
                    ui.incoming(new Request(sock,model));
                }catch(IOException bad){try{sock.close();}catch(IOException ignored){}}
            }
        }catch(IOException e){if(!closed)ui.error("无法监听端口 39871，可从本机主动连接另一台设备");}
    }
    byte[] beacon()throws IOException{
        ByteArrayOutputStream buf=new ByteArrayOutputStream();
        DataOutputStream out=new DataOutputStream(buf);
        out.writeInt(MAGIC);out.writeLong(id);out.writeUTF(name);
        return buf.toByteArray();
    }
    void readBeacon(DatagramPacket packet)throws IOException{
        InetAddress ip=packet.getAddress();
        if(!allowed(ip))return;
        DataInputStream in=new DataInputStream(new ByteArrayInputStream(packet.getData(),packet.getOffset(),packet.getLength()));
        if(in.readInt()!=MAGIC||in.readLong()==id)return;
        String model=clean(in.readUTF());
        if(in.available()==0&&!closed)ui.found(ip,model);
    }
    void discover(){
        try(MulticastSocket s=new MulticastSocket(null)){
            udp=s;if(closed)return;
            s.setReuseAddress(true);s.setBroadcast(true);s.setTimeToLive(1);
            s.bind(new InetSocketAddress(testing?local.get(0):null,PORT));
            listening.countDown();s.setSoTimeout(600);
            Set<InetAddress> targets=new LinkedHashSet<>();
            InetAddress group=InetAddress.getByName(GROUP);
            if(!testing){
                targets.add(InetAddress.getByName("255.255.255.255"));
                for(InetAddress ip:local)try{
                    NetworkInterface nic=NetworkInterface.getByInetAddress(ip);
                    if(nic==null)continue;
                    for(InterfaceAddress entry:nic.getInterfaceAddresses())
                        if(entry.getBroadcast()!=null)targets.add(entry.getBroadcast());
                    s.joinGroup(new InetSocketAddress(group,PORT),nic);
                }catch(IOException|RuntimeException ignored){}
            }
            byte[] msg=beacon();
            long last=System.nanoTime()-3000000000L;
            while(!closed){
                if(System.nanoTime()-last>1800000000L){
                    last=System.nanoTime();
                    for(InetAddress dest:targets)try{s.send(new DatagramPacket(msg,msg.length,dest,PORT));}catch(IOException ignored){}
                    if(!testing)for(InetAddress ip:local)try{
                        s.setInterface(ip);s.send(new DatagramPacket(msg,msg.length,group,PORT));
                    }catch(IOException ignored){}
                }
                DatagramPacket p=new DatagramPacket(new byte[256],256);
                try{s.receive(p);readBeacon(p);}catch(SocketTimeoutException timeout){}catch(IOException malformed){if(s.isClosed())return;}
            }
        }catch(IOException|RuntimeException e){if(!closed)ui.error("自动发现不可用，请输入对方的局域网 IP");}
    }
    void request(InetAddress ip){
        if(closed)return;
        pool.execute(()->{
            Socket s=new Socket();
            boolean handed=false;
            try{
                outgoing=s;if(closed)return;
                if(!allowed(ip))throw new IOException("地址无效");
                s.connect(new InetSocketAddress(ip,PORT),5000);
                s.setSoTimeout(45000);
                DataOutputStream out=new DataOutputStream(s.getOutputStream());
                out.writeInt(MAGIC);out.writeUTF(name);out.flush();
                String text=new DataInputStream(s.getInputStream()).readUTF();
                if(text.isEmpty()){if(!closed)ui.error("对方未接受同步");return;}
                LanSync.Pair offer=LanSync.Pair.parse(text,ip);
                if(!ip.equals(offer.address))throw new IOException("设备地址变化");
                outgoing=null;
                if(!closed){ui.ready(offer,s);handed=true;}
            }catch(SocketTimeoutException e){if(!closed)ui.error("连接或等待接收超时。请保持两端同步页打开，校园网隔离时改用手机热点");}
            catch(IOException e){if(!closed)ui.error("无法连接 "+ip.getHostAddress()+"，请确认两端版本、同步页和网络，或改用热点");}
            finally{if(!handed)try{s.close();}catch(IOException ignored){}}
        });
    }
    public void close(){
        closed=true;
        for(Closeable c:new Closeable[]{server,udp,outgoing})if(c!=null)try{c.close();}catch(IOException ignored){}
        pool.shutdownNow();
    }
}
