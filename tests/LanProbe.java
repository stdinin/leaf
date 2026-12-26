package studio.leaf.reader;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import java.io.*;

/** Run from a test-only DEX with the actual app APK first in CLASSPATH. */
public final class LanProbe {
    public static void main(String[] args)throws Exception{
        System.setProperty("leaf.verbose","true");
        File base=new File("/data/local/tmp/probe-"+UUID.randomUUID());
        if(!base.mkdirs())throw new IOException("probe directory");
        try{
            for(int pass=0;pass<1;pass++){
                ExecutorService workers=Executors.newCachedThreadPool();
                File root=new File(base,"pass"+pass);root.mkdir();
                try{
                    LanSync.Identity identity=LanIdentity.load();
                    LanWireTest.lobbyTest(root,identity,workers,InetAddress.getByName("127.0.0.1"));
                    if(pass==0){
                        LanWireTest.parallelDownload(root,identity);
                        LanWireTest.resume(root,identity,workers,InetAddress.getByName("127.0.0.1"));
                    }
                    System.out.println("PASS Android LAN "+pass);
                }finally{workers.shutdownNow();}
            }
        }finally{Archive.deleteTree(base);}
        System.exit(0);
    }
}
