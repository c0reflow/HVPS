import bd.hvps.app.*;
import org.json.JSONObject;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;
import java.util.regex.*;

public final class VisualContractChecks {
    private static int passed;
    private static void check(boolean ok,String text){if(!ok)throw new AssertionError(text);passed++;System.out.println("PASS "+text);}
    public static void main(String[] args) throws Exception {
        check(VisualResult.radius(null)==100 && VisualResult.radius(12.0)==100 && VisualResult.radius(80.0)==160,"adaptive 100m radius floor");
        check(VisualResult.radius(Double.NaN)==100,"invalid accuracy cannot produce NaN radius");
        JSONObject matched=new JSONObject().put("decisionState","MATCHED").put("status","ok").put("source","visual_vicinity")
            .put("lat",23.73).put("lon",90.42).put("landmarkId","survey-1").put("uncertaintyM",20);
        check(VisualResult.parse(matched).getVicinity()!=null,"verified vicinity accepted with uncertainty");
        for(String state:new String[]{"UNCERTAIN","NO_MATCH","GPS_CONFLICT","INSUFFICIENT_REFERENCE_DATA"}){
            JSONObject failure=new JSONObject(matched.toString()).put("decisionState",state);
            check(VisualResult.parse(failure).getVicinity()==null,"no position correction from "+state);
        }
        check(VisualResult.parse(new JSONObject(matched.toString()).put("uncertaintyM",-1)).getDecision()==VisualDecision.UNCERTAIN,"malformed matched result downgraded");
        check(VisualResult.parse(new JSONObject(matched.toString()).put("lat",92)).getVicinity()==null,"invalid coordinates rejected");
        check(VisualResult.parse(new JSONObject(matched.toString()).put("decisionState","NEW_SERVER_STATE")).getDecision()==VisualDecision.UNCERTAIN,"unknown decision fails conservatively");
        JSONObject old=new JSONObject(matched.toString());old.remove("decisionState");
        check(VisualResult.parse(old).getDecision()==VisualDecision.MATCHED,"legacy v1 remains compatible");
        HttpServer server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        final String[] received={""};
        CountDownLatch entered=new CountDownLatch(1),release=new CountDownLatch(1);
        server.createContext("/v1/localize",exchange->{
            received[0]=new String(exchange.getRequestBody().readAllBytes(),StandardCharsets.UTF_8);
            Matcher id=Pattern.compile("name=\"requestId\"\\r\\n\\r\\n([^\\r]+)").matcher(received[0]);
            if(!id.find())throw new AssertionError("Missing requestId");
            byte[] body=new JSONObject().put("status","no_match").put("requestId",id.group(1)).toString().getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200,body.length);exchange.getResponseBody().write(body);exchange.close();
        });
        server.createContext("/slow",exchange->{
            entered.countDown();
            try{release.await(5,TimeUnit.SECONDS);}catch(InterruptedException ex){Thread.currentThread().interrupt();}
            try{exchange.sendResponseHeaders(204,-1);}catch(Exception ignored){}finally{exchange.close();}
        });
        server.start();
        ExecutorService executor=Executors.newSingleThreadExecutor();
        try{
            PilotApi api=new PilotApi("http://127.0.0.1:"+server.getAddress().getPort());
            api.localize(new byte[]{1,2,3},new WalkingMap.Point(23,90),75.0,false);
            check(received[0].contains("name=\"gpsFilter\"\r\n\r\nfalse") && !received[0].contains("name=\"lat\"") && !received[0].contains("name=\"accuracyM\""),"visual-only request omits GPS fields");
            api.localize(new byte[]{1,2,3},new WalkingMap.Point(23,90),75.0,true);
            check(received[0].contains("name=\"accuracyM\"\r\n\r\n75.0") && received[0].contains("name=\"minRadiusM\"\r\n\r\n100") && received[0].contains("name=\"adaptiveRadius\"\r\n\r\ntrue"),"assisted request sends accuracy and retrieval controls");
            ScanCancellation cancellation=new ScanCancellation();
            Future<Boolean> pending=executor.submit(()->{try{api.request("/slow","GET",null,"application/json",null,cancellation);return false;}catch(Exception expected){return true;}});
            check(entered.await(3,TimeUnit.SECONDS),"slow request started");
            cancellation.cancel();
            check(pending.get(3,TimeUnit.SECONDS),"cancellation terminates in-flight connection");
        }finally{release.countDown();executor.shutdownNow();server.stop(0);}
        System.out.println(passed+" Android contract checks passed");
    }
}