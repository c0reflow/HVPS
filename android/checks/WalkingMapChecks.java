import bd.hvps.app.WalkingMap;
import bd.hvps.app.WalkingMap.Point;
import java.util.Arrays;

public class WalkingMapChecks {
    private static int passed;
    private static void check(boolean ok,String name){if(!ok)throw new AssertionError(name);System.out.println("PASS "+name);passed++;}
    public static void main(String[] args){
        Point origin=new Point(23.73,90.42),east=new Point(23.73,90.421),north=new Point(23.731,90.42);
        check(Math.abs(WalkingMap.distance(origin,north)-111.195)<0.1,"WGS84 neighborhood distance");
        check(Math.abs(WalkingMap.bearing(origin,east)-90)<0.01,"east bearing");
        check(WalkingMap.relative(5,355)==10 && WalkingMap.relative(355,5)==-10,"heading wrap");
        boolean invalid=false;try{new Point(Double.NaN,90);}catch(IllegalArgumentException expected){invalid=true;}
        check(invalid,"invalid coordinate rejected");
        WalkingMap map=new WalkingMap();
        map.points.put(1L,origin);map.points.put(2L,north);map.points.put(3L,east);
        map.ways.add(new WalkingMap.Way(Arrays.asList(1L,2L,3L),"Walk","footway",true));
        map.ways.add(new WalkingMap.Way(Arrays.asList(1L,3L),"Private","service",false));map.index();
        check(map.route(origin,east).size()==3,"pedestrian path avoids restricted shortcut");
        check(map.route(east,origin).get(0)==east,"reverse route preserves direction");
        check(map.route(origin,new Point(0,0)).isEmpty(),"outside coverage produces no route");
        map.blocked.add(2L);map.index();
        check(map.route(origin,east).isEmpty(),"barrier disconnects graph");
        System.out.println(passed+" checks passed");
    }
}
