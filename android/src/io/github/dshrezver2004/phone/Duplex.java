package io.github.dshrezver2004.phone;

import java.io.*;
import java.net.*;

final class Duplex {
    private static void quiet(Closeable c){try{c.close();}catch(IOException ignored){}}
    // Conscrypt requires a real TCP file descriptor. Create a single, authenticated
    // loopback pair, close its listener before returning and relay only TLS records.
    static Socket wrap(Closeable radio,InputStream rx,OutputStream tx)throws IOException{
        InetAddress local=InetAddress.getByName("127.0.0.1");
        Socket tls=new Socket(Proxy.NO_PROXY){
            // Closing TLS must release RFCOMM immediately, not only when a
            // blocked pump wakes up later and interferes with a new dial.
            private final java.util.concurrent.atomic.AtomicBoolean done=new java.util.concurrent.atomic.AtomicBoolean();
            @Override public void close()throws IOException{
                if(done.compareAndSet(false,true))try{super.close();}finally{quiet(radio);}
            }
        };
        try(ServerSocket accept=new ServerSocket(0,1,local)){
            accept.setSoTimeout(1800);
            tls.connect(new InetSocketAddress(local,accept.getLocalPort()),1800);
            Socket bridge=accept.accept();
            if(!bridge.getRemoteSocketAddress().equals(tls.getLocalSocketAddress())){
                quiet(bridge);throw new IOException("Foreign peer");
            }
            bridge.setTcpNoDelay(true);tls.setTcpNoDelay(true);
            Runnable stop=()->{quiet(bridge);quiet(tls);};
            pump(bridge.getInputStream(),tx,stop);pump(rx,bridge.getOutputStream(),stop);
            return tls;
        }catch(IOException e){quiet(tls);throw e;}
    }
    private static void pump(InputStream src,OutputStream dst,Runnable stop){
        Thread thread=new Thread(()->{
            try{
                byte[] b=new byte[8192];int n;
                while((n=src.read(b))!=-1)dst.write(b,0,n);
            }catch(IOException ignored){}finally{stop.run();}
        },"rez-tls");
        thread.setDaemon(true);thread.start();
    }
}
