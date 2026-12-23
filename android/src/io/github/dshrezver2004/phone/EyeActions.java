package io.github.dshrezver2004.phone;

/** The OS owns the double-tap time window. No request is made on DOWN or UP. */
final class EyeActions {
    private final Runnable red,blue,exit;
    private boolean used;
    static String title(boolean independent,boolean takeover){
        return independent?"独立聊天":takeover?"远程接管":"远程对话";
    }
    EyeActions(Runnable r,Runnable b,Runnable leave){red=r;blue=b;exit=leave;}
    void down(){used=false;}
    void single(){if(!used){used=true;red.run();}}
    void twice(){used=true;blue.run();}
    void hold(){used=true;exit.run();}
}
