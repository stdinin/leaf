package studio.leaf.reader;

import java.io.*;
import java.math.BigInteger;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.spec.ECGenParameterSpec;
import java.text.SimpleDateFormat;
import java.util.*;
import javax.net.ssl.*;
import javax.security.auth.x500.X500Principal;

/** One ephemeral P-256 TLS server identity per accepted connection.
 * The public certificate fingerprint is sent on that same socket before TLS.
 * Neither the Android hardware keystore nor the application signing key is used.
 */
final class LanIdentity {
    private static final byte[] ALGORITHM={48,10,6,8,42,(byte)134,72,(byte)206,61,4,3,2}; // ecdsa-with-SHA256
    static LanSync.Identity load()throws Exception{
        SecureRandom rng=new SecureRandom();
        KeyPairGenerator generator=KeyPairGenerator.getInstance("EC");
        generator.initialize(new ECGenParameterSpec("secp256r1"),rng);
        KeyPair pair=generator.generateKeyPair();
        X509Certificate cert=certificate(pair,rng);
        cert.verify(pair.getPublic());
        cert.checkValidity();
        X509ExtendedKeyManager server=new X509ExtendedKeyManager(){
            boolean ec(String type){return "EC".equalsIgnoreCase(type)||"EC_EC".equalsIgnoreCase(type);}
            public String[] getClientAliases(String type,Principal[] issuers){return null;}
            public String chooseClientAlias(String[] types,Principal[] issuers,Socket socket){return null;}
            public String[] getServerAliases(String type,Principal[] issuers){return ec(type)?new String[]{"leaf"}:null;}
            public String chooseServerAlias(String type,Principal[] issuers,Socket socket){return ec(type)?"leaf":null;}
            public String chooseEngineServerAlias(String type,Principal[] issuers,SSLEngine engine){return ec(type)?"leaf":null;}
            public X509Certificate[] getCertificateChain(String alias){return "leaf".equals(alias)?new X509Certificate[]{cert}:null;}
            public PrivateKey getPrivateKey(String alias){return "leaf".equals(alias)?pair.getPrivate():null;}
        };
        SSLContext tls=SSLContext.getInstance("TLS");
        tls.init(new KeyManager[]{server},null,rng);
        return new LanSync.Identity(tls,MessageDigest.getInstance("SHA-256").digest(cert.getEncoded()));
    }
    // Fixed DER schema for a short-lived self-signed X.509 certificate, no extensions.
    private static X509Certificate certificate(KeyPair pair,SecureRandom random)throws Exception{
        long now=System.currentTimeMillis();
        byte[] name=new X500Principal("CN=Leaf LAN").getEncoded();
        byte[] tbs=der(48,der(2,new BigInteger(126,random).setBit(126).toByteArray()),
            ALGORITHM,name,der(48,utc(now-600000),utc(now+86400000)),name,pair.getPublic().getEncoded());
        Signature sig=Signature.getInstance("SHA256withECDSA");
        sig.initSign(pair.getPrivate(),random);sig.update(tbs);
        byte[] encoded=der(48,tbs,ALGORITHM,der(3,new byte[]{0},sig.sign()));
        return (X509Certificate)CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(encoded));
    }
    private static byte[] utc(long ms){
        SimpleDateFormat fmt=new SimpleDateFormat("yyyyMMddHHmmss'Z'",Locale.US);
        fmt.setTimeZone(TimeZone.getTimeZone("UTC"));
        String time=fmt.format(new Date(ms));
        return time.compareTo("2050")<0?der(23,time.substring(2).getBytes(StandardCharsets.US_ASCII)):
            der(24,time.getBytes(StandardCharsets.US_ASCII));
    }
    private static byte[] der(int tag,byte[]... parts){
        int n=0;for(byte[] b:parts)n+=b.length;
        ByteArrayOutputStream bytes=new ByteArrayOutputStream(n+4);
        bytes.write(tag);
        if(n>255){bytes.write(130);bytes.write(n>>>8);}
        else if(n>=128)bytes.write(129);
        bytes.write(n);
        for(byte[] b:parts)bytes.write(b,0,b.length);
        return bytes.toByteArray();
    }
}
