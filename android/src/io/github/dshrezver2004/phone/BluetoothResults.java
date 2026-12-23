package io.github.dshrezver2004.phone;
import java.util.*;

/** Metadata is a discovery hint only. Never infer authority from a device name or class. */
final class BluetoothResults {
    static final int UNKNOWN=-1;
    static final class Row {
        final String id;
        String name="",alias="";
        boolean paired,service;
        int type=UNKNOWN,rssi=Integer.MIN_VALUE;
        long observed;
        Row(String key){id=key;}
        String title(){return alias.isEmpty()?name:alias;}
        int group(){return paired?0:!title().isEmpty()||type>0&&type!=0x1f00||service?1:2;}
        String signal(){return rssi==Integer.MIN_VALUE?"":rssi+" dBm";}
    }
    final LinkedHashMap<String,Row> known=new LinkedHashMap<>();
    static String clean(String s){
        if(s==null)return "";
        String n=s.replaceAll("[\\p{Cc}\\p{Cf}]","").trim();
        if(n.matches("(?i)(?:[a-f0-9]{2}[:-]){5}[a-f0-9]{2}|[a-f0-9]{12}|(?:bt://)?(?:[a-f0-9]{2}:){5}[a-f0-9]{2}"))return "";
        return n.substring(0,Math.min(128,n.length()));
    }
    void add(String address,String name,String alias,int type,boolean paired,int rssi,boolean service,boolean seen,long now){
        if(!seen&&!paired&&!known.containsKey(address))return;
        Row row=known.computeIfAbsent(address,Row::new);
        String n=clean(name);
        if(!n.isEmpty())row.name=n;
        if(alias!=null)row.alias=clean(alias);
        if(type>0&&type!=0x1f00)row.type=type;
        row.paired=paired;row.service|=service;
        if(seen||row.observed==0)row.observed=now;
        if(rssi>=-127&&rssi<=20)row.rssi=rssi;
    }
    ArrayList<Row> sorted(long now){
        for(Iterator<Row> it=known.values().iterator();it.hasNext();){
            Row r=it.next();
            if(now-r.observed>45000){if(!r.paired)it.remove();else r.rssi=Integer.MIN_VALUE;}
        }
        ArrayList<Row> rows=new ArrayList<>(known.values());
        rows.sort(Comparator.comparingInt(Row::group).thenComparing((a,b)->Integer.compare(b.rssi,a.rssi)));
        return rows;
    }
}
