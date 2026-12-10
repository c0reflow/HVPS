package bd.hvps.app;

import java.util.List;

/** GPS-only route progress. No server or fabricated position is needed. */
public final class Guidance {
    private Guidance() {}

    public static boolean canGuide(long now,long positionTime,long headingTime,boolean headingKnown){
        return headingKnown && now-positionTime>=0 && now-positionTime<30000 && now-headingTime>=0 && now-headingTime<3000;
    }

    public static double crossTrack(WalkingMap.Point p, WalkingMap.Point a, WalkingMap.Point b) {
        double length=WalkingMap.distance(a,b);
        if(length<0.1)return WalkingMap.distance(p,a);
        double delta=Math.toRadians(WalkingMap.relative(WalkingMap.bearing(a,p),WalkingMap.bearing(a,b)));
        double distance=WalkingMap.distance(a,p);
        double projection=Math.max(0,Math.min(length,distance*Math.cos(delta)));
        return Math.hypot(distance*Math.sin(delta),distance*Math.cos(delta)-projection);
    }

    public static int advance(WalkingMap.Point p,List<WalkingMap.Point> route,int next,Double accuracy) {
        int index=Math.max(0,Math.min(next,route.size()));
        if(accuracy==null || accuracy>50)return index;
        while(index<route.size()) {
            WalkingMap.Point target=route.get(index);
            if(WalkingMap.distance(p,target)<12){index++;continue;}
            if(index==0)break;
            WalkingMap.Point previous=route.get(index-1);
            double distance=WalkingMap.distance(previous,p);
            double delta=Math.toRadians(WalkingMap.relative(WalkingMap.bearing(previous,p),WalkingMap.bearing(previous,target)));
            if(distance*Math.cos(delta)>WalkingMap.distance(previous,target) &&
                crossTrack(p,previous,target)<20)index++;
            else break;
        }
        return index;
    }

    public static double remaining(WalkingMap.Point p,WalkingMap.Point destination,List<WalkingMap.Point> route,int next) {
        if(next>=route.size() || route.isEmpty())return WalkingMap.distance(p,destination);
        int index=Math.max(0,next);
        double distance=WalkingMap.distance(p,route.get(index));
        for(int i=index;i<route.size()-1;i++)distance+=WalkingMap.distance(route.get(i),route.get(i+1));
        return distance+WalkingMap.distance(route.get(route.size()-1),destination);
    }

    public static String turn(WalkingMap.Point p,List<WalkingMap.Point> route,int next,Double accuracy) {
        if(next<1 || next>=route.size()-1 || accuracy==null || accuracy>30)return null;
        double distance=WalkingMap.distance(p,route.get(next));
        if(distance>55)return null;
        double angle=WalkingMap.relative(WalkingMap.bearing(route.get(next),route.get(next+1)),
            WalkingMap.bearing(route.get(next-1),route.get(next)));
        if(Math.abs(angle)<35 || Math.abs(angle)>155)return null;
        return (angle>0?"Bear right":"Bear left")+" in "+Math.round(distance)+" m";
    }
}