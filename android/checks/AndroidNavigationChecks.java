import bd.hvps.app.*;
import java.util.*;

public final class AndroidNavigationChecks {
    private static int count;
    private static void check(boolean value,String label){if(!value)throw new AssertionError(label);count++;System.out.println("PASS "+label);}
    public static void main(String[] args){
        WalkingMap.Point start=new WalkingMap.Point(23.73,90.42);
        WalkingMap.Point east=new WalkingMap.Point(23.73,90.421);
        WalkingMap.Point north=new WalkingMap.Point(23.731,90.421);
        WalkingMap graph=new WalkingMap();
        graph.points.put(1L,start);graph.points.put(2L,east);graph.points.put(3L,north);
        graph.ways.add(new WalkingMap.Way(Arrays.asList(1L,2L,3L),"Walking street","footway",true));graph.index();
        List<WalkingMap.Point> route=graph.route(start,north);
        check(route.size()==3,"GPS-only route uses saved walking graph");
        check(Guidance.advance(start,route,0,8.0)==1,"start waypoint advances from real position input");
        check(Guidance.advance(east,route,1,8.0)==2,"next waypoint advances on approach");
        check(Guidance.advance(east,route,1,100.0)==1,"weak GPS cannot skip route progress");
        check(Guidance.turn(new WalkingMap.Point(23.73,90.4208),route,1,8.0).startsWith("Bear left"),"route turn derives from actual path bearings");
        check(Guidance.turn(east,route,1,80.0)==null,"weak GPS suppresses turn instruction");
        check(Guidance.remaining(start,north,route,1)>WalkingMap.distance(start,north),"remaining distance follows streets");
        check(Math.abs(Guidance.remaining(start,north,Collections.emptyList(),0)-WalkingMap.distance(start,north))<0.01,"outside graph uses direct distance");
        check(Guidance.canGuide(20000,19000,19500,true),"fresh GPS and heading enable direction");
        check(!Guidance.canGuide(60000,10000,59500,true),"stale GPS hides direction");
        check(!Guidance.canGuide(60000,59500,50000,true),"stale heading hides direction");
        check(!Guidance.canGuide(20000,19000,19500,false),"missing heading hides direction");
        check(!Guidance.canGuide(20000,21000,19500,true),"future timestamps cannot appear fresh");
        System.out.println(count+" GPS-only navigation checks passed; no backend calls");
    }
}