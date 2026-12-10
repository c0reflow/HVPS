import bd.hvps.app.PilotApi;
import bd.hvps.app.WalkingMap.Point;
import org.json.JSONObject;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.nio.charset.StandardCharsets;
import java.time.Instant;

public class AndroidClientChecks {
    private static void check(boolean condition,String label){if(!condition)throw new AssertionError(label);System.out.println("PASS "+label);}
    public static void main(String[] args) throws Exception {
        PilotApi api=new PilotApi(args[0]);
        byte[] photo=Files.readAllBytes(Paths.get(args[1],"l01_query.jpg"));
        JSONObject match=api.localize(photo,new Point(23.73015,90.42015),15.0);
        check(match.getString("status").equals("ok") && match.getString("source").equals("visual_vicinity"),"actual Android multipart client recognizes held-out fixture");
        byte[] negative=Files.readAllBytes(Paths.get(args[1],"unrelated.jpg"));
        check(api.localize(negative,null,null).getString("status").equals("no_match"),"Android client handles unrelated image without GPS");
        check(api.request("/v1/address?lat=23.73015&lon=90.42015","GET",null,"application/json",null).getString("status").equals("ok"),"landmark address");
        JSONObject session=api.request("/v1/shares","POST","{}".getBytes(StandardCharsets.UTF_8),"application/json",null);
        String id=session.getString("id"), token=session.getString("writeToken");
        JSONObject fix=new JSONObject().put("source","gps").put("lat",23.73).put("lon",90.42).put("accuracyMeters",JSONObject.NULL).put("timestamp",Instant.now().toString());
        api.request("/v1/shares/"+id+"/position","PUT",fix.toString().getBytes(StandardCharsets.UTF_8),"application/json",token);
        String viewer="/v1/view/"+session.getString("viewerToken");
        check(api.request(viewer,"GET",null,"application/json",null).getJSONObject("position").getDouble("lat")==23.73,"Android share write and viewer read");
        api.request("/v1/shares/"+id,"DELETE",null,"application/json",token);
        boolean revoked=false;try{api.request(viewer,"GET",null,"application/json",null);}catch(IllegalArgumentException expected){revoked=expected.getMessage().contains("404");}
        check(revoked,"Android client revoke");
        System.out.println("5 client checks passed");
    }
}
