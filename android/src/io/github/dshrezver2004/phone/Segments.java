package io.github.dshrezver2004.phone;

/** Readable slices over one immutable snapshot. Preserve the reader's segment as the tail grows. */
final class Segments {
    static final int SIZE=6144;
    private int selected=-1;
    int count(String s){return Math.max(1,(s.length()+SIZE-1)/SIZE);}
    int index(String s,boolean follow){return selected<0?(follow?count(s)-1:0):Math.min(count(s)-1,selected);}
    private int cut(String s,int n){
        int k=Math.min(s.length(),Math.max(0,n*SIZE));
        return k>0&&k<s.length()&&Character.isLowSurrogate(s.charAt(k))?k-1:k;
    }
    String show(String s,boolean follow){int n=index(s,follow);return s.substring(cut(s,n),cut(s,n+1));}
    void go(String s,int n,boolean follow){selected=follow&&n>=count(s)-1?-1:Math.max(0,Math.min(n,count(s)-1));}
}
