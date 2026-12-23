package io.github.dshrezver2004.phone;
import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.util.*;
import java.util.concurrent.*;
import org.java_websocket.client.WebSocketClient;
import org.java_websocket.drafts.Draft_6455;
import org.java_websocket.handshake.ServerHandshake;

/** Optional outbound WSS. Android validates the relay's public certificate.
 * Inside this link Nearby always verifies the original computer's TLS identity. */
final class RelaySocket extends WebSocketClient implements Closeable {
    private final CountDownLatch ready=new CountDownLatch(1);
    private final PipedInputStream input=new PipedInputStream(131072);
    private final PipedOutputStream writer=new PipedOutputStream(input);
    private final String code;
    private volatile boolean paired;
    private volatile javax.net.ssl.SSLException tlsFailure;
    private RelaySocket(URI uri,String pin)throws IOException{
        super(uri,new Draft_6455(Collections.emptyList(),262144),Collections.emptyMap(),6500);
        code=pin.substring(0,32);
        setConnectionLostTimeout(25);
    }
    static Socket dial(String name,String pin)throws IOException{
        if(!Nearby.validRelay("https://"+name)||!pin.matches("[0-9a-f]{64}"))throw new Host.Failure("中继地址无效。");
        return open(URI.create("wss://"+name+"/dshrez/v1"),pin);
    }
    static Socket open(URI uri,String pin)throws IOException{
        if(!"wss".equals(uri.getScheme()))throw new Host.Failure("中继需要 HTTPS。");
        RelaySocket link=new RelaySocket(uri,pin);
        try{
            link.connect();
            if(!link.ready.await(10,TimeUnit.SECONDS)||!link.paired||!link.isOpen()){
                if(link.tlsFailure!=null)throw link.tlsFailure;
                throw new SocketTimeoutException();
            }
            return Duplex.wrap(link,link.input,new OutputStream(){
                public void write(int b)throws IOException{write(new byte[]{(byte)b},0,1);}
                public void write(byte[] b,int at,int n)throws IOException{
                    if(!link.isOpen())throw new EOFException();
                    // Backpressure the single duplex writer. The WS library otherwise
                    // accepts an unbounded number of frames on a stalled mobile link.
                    long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(8);
                    while(link.hasBufferedData()){
                        if(!link.isOpen()||System.nanoTime()>=deadline)throw new SocketTimeoutException();
                        try{Thread.sleep(2);}catch(InterruptedException e){Thread.currentThread().interrupt();throw new InterruptedIOException();}
                    }
                    try{link.send(Arrays.copyOfRange(b,at,at+n));}catch(RuntimeException e){throw new EOFException();}
                }
            });
        }catch(InterruptedException e){link.close();Thread.currentThread().interrupt();throw new IOException();}
        catch(IOException e){link.close();throw e;}
    }
    public void onOpen(ServerHandshake response){send(Host.obj("v",1,"role","phone","room",code).toString());}
    public void onMessage(String message){
        if(paired||!"ready-v1".equals(message)){close();return;}
        paired=true;ready.countDown();
    }
    public void onMessage(ByteBuffer message){
        if(!paired){close();return;}
        byte[] b=new byte[message.remaining()];message.get(b);
        try{writer.write(b);writer.flush();}catch(IOException e){close();}
    }
    private void finish(){ready.countDown();try{writer.close();}catch(IOException ignored){}}
    public void onClose(int code,String reason,boolean remote){finish();}
    public void onError(Exception e){
        if(e instanceof javax.net.ssl.SSLException)tlsFailure=(javax.net.ssl.SSLException)e;
        finish();
    }
}
