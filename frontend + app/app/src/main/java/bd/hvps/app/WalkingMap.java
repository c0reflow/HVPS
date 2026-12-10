package bd.hvps.app;

import java.util.*;

/** Small OSM walking graph. All public coordinates are WGS84 degrees. */
public final class WalkingMap {
    public static final class Point {
        public final double lat, lon;
        public Point(double lat, double lon) {
            if (Double.isNaN(lat) || Double.isNaN(lon) || Math.abs(lat)>90 || Math.abs(lon)>180)
                throw new IllegalArgumentException("Invalid coordinate");
            this.lat=lat; this.lon=lon;
        }
    }
    public static double distance(Point a, Point b) {
        double r=Math.PI/180, dy=(b.lat-a.lat)*r, dx=(b.lon-a.lon)*r;
        double h=Math.pow(Math.sin(dy/2),2)+Math.cos(a.lat*r)*Math.cos(b.lat*r)*Math.pow(Math.sin(dx/2),2);
        return 12742000*Math.asin(Math.sqrt(Math.min(1,h)));
    }
    public static double bearing(Point a, Point b) {
        double r=Math.PI/180, dx=(b.lon-a.lon)*r;
        return (Math.toDegrees(Math.atan2(Math.sin(dx)*Math.cos(b.lat*r),
            Math.cos(a.lat*r)*Math.sin(b.lat*r)-Math.sin(a.lat*r)*Math.cos(b.lat*r)*Math.cos(dx)))+360)%360;
    }
    public static double relative(double bearing,double heading){return ((bearing-heading+540)%360)-180;}
    public static final class Way {
        public final List<Long> nodes;
        public final String name, kind;
        public final boolean walk;
        public Way(List<Long> nodes,String name,String kind,boolean walk){
            this.nodes=nodes;this.name=name;this.kind=kind;this.walk=walk;
        }
    }
    public final Map<Long,Point> points=new HashMap<>();
    public final List<Way> ways=new ArrayList<>();
    public final Set<Long> blocked=new HashSet<>();
    private final Map<Long,List<Long>> edges=new HashMap<>();
    public void index(){
        edges.clear();
        for(Way way:ways) if(way.walk){
            for(int i=1;i<way.nodes.size();i++){
                long a=way.nodes.get(i-1),b=way.nodes.get(i);
                if(!points.containsKey(a)||!points.containsKey(b)||blocked.contains(a)||blocked.contains(b)) continue;
                if(!edges.containsKey(a))edges.put(a,new ArrayList<>());
                edges.get(a).add(b);
                if(!edges.containsKey(b))edges.put(b,new ArrayList<>());
                edges.get(b).add(a);
            }
        }
    }
    private Long nearest(Point p){
        Long found=null; double best=75;
        for(long id:edges.keySet()){double d=distance(p,points.get(id));if(d<best){best=d;found=id;}}
        return found;
    }
    private static final class Visit implements Comparable<Visit>{
        final long id;final double cost;
        Visit(long id,double cost){this.id=id;this.cost=cost;}
        public int compareTo(Visit v){return Double.compare(cost,v.cost);}
    }
    public List<Point> route(Point start,Point end){
        Long a=nearest(start),b=nearest(end);
        if(a==null||b==null||a.equals(b))return Collections.emptyList();
        Map<Long,Long> prev=new HashMap<>();Map<Long,Double> costs=new HashMap<>();
        PriorityQueue<Visit> q=new PriorityQueue<>();q.add(new Visit(a,0));costs.put(a,0.0);
        while(!q.isEmpty()){
            Visit v=q.remove();if(v.cost>costs.get(v.id))continue;
            if(v.id==b){LinkedList<Point> path=new LinkedList<>();long id=b;
                while(id!=a){path.addFirst(points.get(id));id=prev.get(id);}path.addFirst(points.get(a));return path;}
            for(long n:edges.get(v.id)){double cost=v.cost+distance(points.get(v.id),points.get(n));
                if(cost<(costs.containsKey(n)?costs.get(n):Double.POSITIVE_INFINITY)){prev.put(n,v.id);costs.put(n,cost);q.add(new Visit(n,cost));}}
        }
        return Collections.emptyList();
    }
}
