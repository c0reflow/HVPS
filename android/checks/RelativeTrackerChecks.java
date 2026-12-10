import bd.hvps.app.RelativeTracker;
import java.util.Random;

public final class RelativeTrackerChecks {
    private static void check(boolean ok,String text){if(!ok)throw new AssertionError(text);System.out.println("PASS "+text);}
    public static void main(String[] args){
        int w=320,h=240;
        byte[] scene=new byte[w*h];
        Random rng=new Random(42);
        for(int i=0;i<scene.length;i++)scene[i]=(byte)rng.nextInt(256);
        // Smooth random texture, then translate it exactly on the test canvas.
        for(int pass=0;pass<3;pass++){
            byte[] next=scene.clone();
            for(int y=1;y<h-1;y++)for(int x=1;x<w-1;x++){
                int sum=0;
                for(int dy=-1;dy<=1;dy++)for(int dx=-1;dx<=1;dx++)sum+=scene[(y+dy)*w+x+dx]&255;
                next[y*w+x]=(byte)(sum/9);
            }
            scene=next;
        }
        byte[] shifted=new byte[w*h];
        for(int y=2;y<h;y++)for(int x=3;x<w;x++)shifted[y*w+x]=scene[(y-2)*w+x-3];
        RelativeTracker tracker=new RelativeTracker();
        RelativeTracker.Estimate initial=tracker.push(scene,w,h,1000);
        check(initial.features>=24 && initial.keyframe,"Shi-Tomasi detects textured keyframe");
        RelativeTracker.Estimate tracked=tracker.push(shifted,w,h,1150);
        check(tracked.features>=12,"pyramidal LK tracks translated frame");
        check(Math.abs(tracked.flowPixels-Math.sqrt(13))<0.6,"reported pixel flow matches known image translation");
        check(tracker.push(shifted,w,h,1150).quality.equals("lost"),"non-monotonic frames rejected");
        RelativeTracker.Estimate blank=tracker.push(new byte[w*h],w,h,1300);
        check(blank.quality.equals("lost"),"occluded frame reports tracking loss");
        tracker.reset();
        check(tracker.push(new byte[w*h],w,h,2000).quality.equals("lost"),"textureless scene cannot initialize");
        check(tracker.push(scene,w,h,4000).quality.equals("initializing"),"long gap reinitializes instead of fabricating motion");
        System.out.println("7 relative flow checks passed. Synthetic images only; no metric pose evaluated.");
    }
}