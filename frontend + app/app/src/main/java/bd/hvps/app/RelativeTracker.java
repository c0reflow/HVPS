package bd.hvps.app;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Portable Shi-Tomasi + pyramidal Lucas-Kanade frontend.
 * Pixel flow only. No camera translation, metric scale or geographic fix is inferred.
 */
public final class RelativeTracker {
    public static final class Estimate {
        public final String quality;
        public final int features;
        public final double flowPixels;
        public final boolean keyframe, recovered;
        public final long timestamp;
        Estimate(String quality,int features,double flowPixels,boolean keyframe,boolean recovered,long timestamp){
            this.quality=quality;this.features=features;this.flowPixels=flowPixels;
            this.keyframe=keyframe;this.recovered=recovered;this.timestamp=timestamp;
        }
    }
    private static final class Corner {
        final float x,y;
        final double score;
        Corner(float x,float y,double score){this.x=x;this.y=y;this.score=score;}
    }
    private static final class Image {
        final int w,h;
        final float[] data;
        Image(int w,int h,float[] data){this.w=w;this.h=h;this.data=data;}
        float sample(float x,float y) {
            int ix=(int)x,iy=(int)y;
            float ax=x-ix,ay=y-iy;
            int i=iy*w+ix;
            return (data[i]*(1-ax)+data[i+1]*ax)*(1-ay)+(data[i+w]*(1-ax)+data[i+w+1]*ax)*ay;
        }
        boolean inside(float x,float y,int margin){return x>=margin&&y>=margin&&x<w-margin-1&&y<h-margin-1;}
    }
    private Image[] previous, keyframe;
    private List<Corner> features=Collections.emptyList(), keyFeatures=Collections.emptyList();
    private long lastTimestamp=-1, keyTime;
    private int frames;
    public void reset(){previous=null;keyframe=null;features=Collections.emptyList();keyFeatures=Collections.emptyList();lastTimestamp=-1;frames=0;}

    public Estimate push(byte[] gray,int width,int height,long timestamp) {
        if(width<80||height<60||gray.length<width*height||timestamp<=lastTimestamp)
            return new Estimate("lost",0,0,false,false,timestamp);
        Image[] current=pyramid(gray,width,height);
        if(previous==null || previous[0].w!=width || previous[0].h!=height || timestamp-lastTimestamp>1500){
            previous=current;features=detect(current[0]);keyframe=current;keyFeatures=features;keyTime=timestamp;
            lastTimestamp=timestamp;frames=0;
            return new Estimate(features.size()>=12?"initializing":"lost",features.size(),0,true,false,timestamp);
        }
        List<Corner> tracked=new ArrayList<>();
        List<Double> movements=new ArrayList<>();
        track(previous,current,features,tracked,movements);
        boolean recovered=false;
        if(tracked.size()<12 && keyframe!=null && timestamp-keyTime<12000){
            tracked.clear();movements.clear();
            track(keyframe,current,keyFeatures,tracked,movements);
            recovered=tracked.size()>=12;
        }
        int count=tracked.size();
        double flow=median(movements);
        String quality=count>=24?"relative":count>=12?"degraded":"lost";
        frames++;
        boolean renew=count<24 || frames>=20 || flow>15;
        if(renew){
            features=detect(current[0]);
            if(count>=12 || keyframe==null || timestamp-keyTime>=12000) {
                keyframe=current;keyFeatures=features;keyTime=timestamp;
            }
            frames=0;
        }else features=tracked;
        previous=current;lastTimestamp=timestamp;
        return new Estimate(quality,count,flow,renew,recovered,timestamp);
    }

    private void track(Image[] from,Image[] to,List<Corner> points,List<Corner> out,List<Double> movement) {
        for(Corner p:points) {
            float[] next=flow(from,to,p.x,p.y);
            if(next==null)continue;
            float[] back=flow(to,from,next[0],next[1]);
            if(back==null || Math.hypot(back[0]-p.x,back[1]-p.y)>1.2)continue;
            out.add(new Corner(next[0],next[1],p.score));
            movement.add(Math.hypot(next[0]-p.x,next[1]-p.y));
        }
    }
    private float[] flow(Image[] from,Image[] to,float px,float py) {
        float dx=0,dy=0;
        for(int level=from.length-1;level>=0;level--){
            if(level<from.length-1){dx*=2;dy*=2;}
            Image a=from[level],b=to[level];
            float x=px/(1<<level),y=py/(1<<level);
            if(!a.inside(x,y,5))return null;
            for(int iteration=0;iteration<12;iteration++){
                if(!b.inside(x+dx,y+dy,5))return null;
                double xx=0,xy=0,yy=0,xt=0,yt=0,error=0;
                for(int v=-3;v<=3;v++)for(int u=-3;u<=3;u++){
                    float sx=x+u,sy=y+v;
                    float gx=(a.sample(sx+1,sy)-a.sample(sx-1,sy))/2;
                    float gy=(a.sample(sx,sy+1)-a.sample(sx,sy-1))/2;
                    float residual=b.sample(sx+dx,sy+dy)-a.sample(sx,sy);
                    xx+=gx*gx;xy+=gx*gy;yy+=gy*gy;xt+=gx*residual;yt+=gy*residual;
                    error+=Math.abs(residual);
                }
                double det=xx*yy-xy*xy;
                if(det<1 || (iteration==11 && error/49>28))return null;
                float ux=(float)((xy*yt-yy*xt)/det),uy=(float)((xy*xt-xx*yt)/det);
                if(Float.isNaN(ux)||Float.isNaN(uy)||Math.abs(ux)>8||Math.abs(uy)>8)return null;
                dx+=ux;dy+=uy;
                if(ux*ux+uy*uy<0.001)break;
            }
        }
        if(!to[0].inside(px+dx,py+dy,6))return null;
        return new float[]{px+dx,py+dy};
    }
    private Image[] pyramid(byte[] gray,int w,int h) {
        Image[] images=new Image[3];
        float[] values=new float[w*h];
        for(int i=0;i<values.length;i++)values[i]=gray[i]&255;
        images[0]=new Image(w,h,values);
        for(int level=1;level<images.length;level++){
            Image a=images[level-1];int nw=a.w/2,nh=a.h/2;
            float[] smaller=new float[nw*nh];
            for(int y=0;y<nh;y++)for(int x=0;x<nw;x++){
                int i=y*2*a.w+x*2;
                smaller[y*nw+x]=(a.data[i]+a.data[i+1]+a.data[i+a.w]+a.data[i+a.w+1])/4;
            }
            images[level]=new Image(nw,nh,smaller);
        }
        return images;
    }
    private List<Corner> detect(Image image) {
        List<Corner> candidates=new ArrayList<>();
        double maximum=0;
        for(int y=24;y<image.h-24;y+=3)for(int x=24;x<image.w-24;x+=3){
            double xx=0,xy=0,yy=0;
            for(int v=-2;v<=2;v++)for(int u=-2;u<=2;u++){
                int i=(y+v)*image.w+x+u;
                double gx=(image.data[i+1]-image.data[i-1])/2,gy=(image.data[i+image.w]-image.data[i-image.w])/2;
                xx+=gx*gx;xy+=gx*gy;yy+=gy*gy;
            }
            double score=(xx+yy-Math.sqrt((xx-yy)*(xx-yy)+4*xy*xy))/2;
            maximum=Math.max(maximum,score);
            if(score>100)candidates.add(new Corner(x,y,score));
        }
        Collections.sort(candidates,(a,b)->Double.compare(b.score,a.score));
        List<Corner> selected=new ArrayList<>();
        for(Corner p:candidates){
            if(p.score<maximum*0.01)break;
            boolean near=false;
            for(Corner q:selected)if(Math.hypot(q.x-p.x,q.y-p.y)<10){near=true;break;}
            if(!near)selected.add(p);
            if(selected.size()==70)break;
        }
        return selected;
    }
    private static double median(List<Double> values) {
        if(values.isEmpty())return 0;
        Collections.sort(values);return values.get(values.size()/2);
    }
}
