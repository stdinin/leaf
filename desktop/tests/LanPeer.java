package studio.leaf.reader;

import java.io.*;
import java.net.*;
import java.nio.file.Files;
import java.util.Random;

final class LanPeer implements LanSync.Exchange {
    final ShelfMergeTest.Shelf shelf;
    final DataOutputStream reply;
    LanPeer(File root,Socket channel)throws Exception{
        shelf=new ShelfMergeTest.Shelf(root,"android");
        File entry=shelf.add("100","https://example.org/mobile","<p>来自手机</p>");
        byte[] image=new byte[2<<20];
        new Random(99).nextBytes(image);
        Files.write(new File(entry,"i0").toPath(),image);
        shelf.props.put("marks100","[{\"text\":\"手机\",\"memo\":\"移动端标注\"}]");
        reply=new DataOutputStream(channel.getOutputStream());
    }
    public void makeBackup(File out)throws Exception { shelf.saveZip(out); }
    public ShelfMerge.Plan prepare(InputStream in,File stage)throws Exception {
        return ShelfMerge.prepare(Archive.unpack(in,stage),shelf.dir,shelf.props,u->u);
    }
    public void apply(ShelfMerge.Plan plan,File out)throws Exception {plan.apply(shelf::save);}
    public void status(String phase,String code){
        if(code!=null)try{reply.writeUTF(code);reply.flush();}catch(IOException e){throw new UncheckedIOException(e);}
    }
    public LanSync.Identity identity()throws Exception{return LanIdentity.load();}
    public static void main(String[] args)throws Exception {
        File root=new File(args[0]);
        InetAddress addr=InetAddress.getByName("127.0.0.1");
        try(ServerSocket listener=new ServerSocket(LanLobby.PORT,1,addr)){
            listener.setSoTimeout(20000);
            System.out.println("READY");
            try(Socket channel=listener.accept()){
                DataInputStream in=new DataInputStream(channel.getInputStream());
                if(in.readInt()!=LanLobby.MAGIC)throw new AssertionError("magic");
                in.readUTF();
                LanPeer peer=new LanPeer(root,channel);
                LanSync server=new LanSync(peer,new File(root,"stage"));
                server.channel=channel;
                server.run(addr,null);
                if(peer.shelf.count()!=2)throw new AssertionError("missing desktop article");
            }
        }
    }
}
