package io.github.dshrezver2004.phone;
import java.io.*;
import java.net.*;
import java.util.*;
import static io.github.dshrezver2004.phone.Smoke.*;
public final class P2pCheck {
    public static void main(String[] args)throws Exception{
        Thread.setDefaultUncaughtExceptionHandler((t,e)->{e.printStackTrace();System.exit(1);});
        Nearby.foreground=true;
        BufferedReader lines=new BufferedReader(new InputStreamReader(System.in));
        int port=Integer.parseInt(args[0]);
        Nearby.Connector lan=a->new Socket("127.0.0.1",port);
        Nearby.lan=lan;
        P2p.connect=(w,r)->w.connect(r.seed,r.server,args[3].isEmpty()?Collections.singletonList(args[2]):Collections.emptyList(),args[3],true);
        String addr="lan://192.168.70.2",installation=UUID.randomUUID().toString();
        Host h=reopen();
        h.enroll(Host.authenticate(addr,lines.readLine().toCharArray(),"",args[1]));
        h.installation=id->Host.obj("action","installation","instance",installation,"label","Synthetic");
        h.identify();
        check(h.state.quic!=null&&h.state.links.contains(h.state.quic.endpoint()));
        String route=h.state.quic.endpoint(),who=h.state.route(""),sid=Host.text(h.list().get(0),"sessionId");
        System.out.println("PASS TLS enrollment, public key saved under original device");
        Nearby.idle();h=reopen();
        Host.State foreign=h.state.reader();
        foreign.quic=GSON.fromJson(GSON.toJson(h.state.quic),P2p.Route.class);
        new java.security.SecureRandom().nextBytes(foreign.quic.seed);
        foreign.endpoint=route;
        try{new Host(foreign,x->{}).identify();throw new AssertionError("unknown peer");}catch(IOException expected){}
        System.out.println("PASS unregistered QUIC peer refused even with valid inner credential");
        Nearby.idle();h.selectPath(route);
        check(h.state.route("").equals(who)&&!h.list().isEmpty());
        check(h.state.qualityV1);
        Pages.Budget sample=Pages.Budget.of(h.state);
        sample.end(System.nanoTime(),0);
        Nearby.measure(h.state.reader(),()->false);check(sample.rate()==0);
        Nearby.measure(h.state.reader(),()->true);check(sample.rate()>0&&sample.latency()>0);
        System.out.println("PASS visible-only actual authenticated peer payload, no model invocation");
        h.state.sid=sid;h.save();
        h.submit(finished(h,sid),"合成测试",false);finished(h,sid);
        Nearby.idle();h=reopen();h.identify();check(h.state.route("").equals(who));
        h.selectPath(addr);Nearby.idle();Nearby.lan=a->{throw new ConnectException();};
        check(h.reconnect(0)&&route.equals(h.state.endpoint)&&who.equals(h.state.route("")));
        check(!h.list().isEmpty());
        System.out.println("ROTATE");System.out.flush();check(lines.readLine().equals("OK"));
        try{h.list();throw new AssertionError("stale peer");}catch(IOException expected){}
        Nearby.idle();
        try{reopen().identify();throw new AssertionError("stale after dial");}catch(IOException expected){}
        System.out.println("PASS persisted binding, one submission, reconnect, fallback, password rotation closes active and future streams");
        System.exit(0);
    }
}
