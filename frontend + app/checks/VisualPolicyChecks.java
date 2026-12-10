import bd.hvps.app.*;

public final class VisualPolicyChecks {
    private static int passed;
    private static void check(boolean ok,String text){if(!ok)throw new AssertionError(text);passed++;System.out.println("PASS "+text);}
    private static VisualResult result(String status,String decision,double lat,Double uncertainty){
        return VisualResult.fromFields(status,decision,"visual_vicinity","survey-1",lat,90.42,uncertainty,3,160.0);
    }
    public static void main(String[] args){
        check(VisualResult.radius(null)==100 && VisualResult.radius(12.0)==100 && VisualResult.radius(80.0)==160,"adaptive search starts at max(100,2*accuracy)");
        check(VisualResult.radius(Double.NaN)==100 && VisualResult.radius(-1.0)==100,"invalid GPS accuracy handled");
        check(result("ok","MATCHED",23.73,20.0).getVicinity()!=null,"matched reference with uncertainty accepted");
        for(String state:new String[]{"UNCERTAIN","NO_MATCH","GPS_CONFLICT","INSUFFICIENT_REFERENCE_DATA"})
            check(result("ok",state,23.73,20.0).getVicinity()==null,"no position from "+state);
        check(result("ok","MATCHED",92,20.0).getDecision()==VisualDecision.UNCERTAIN,"out-of-range match becomes uncertain");
        check(result("ok","MATCHED",23.73,-1.0).getDecision()==VisualDecision.UNCERTAIN,"negative uncertainty rejected");
        check(result("ok","MATCHED",23.73,null).getDecision()==VisualDecision.UNCERTAIN,"missing uncertainty rejected");
        check(result("ok","NEW_STATE",23.73,20.0).getDecision()==VisualDecision.UNCERTAIN,"unknown decision fails conservatively");
        check(result("no_match","MATCHED",23.73,20.0).getVicinity()==null,"contradictory status cannot become matched");
        check(result("ok",null,23.73,20.0).getDecision()==VisualDecision.MATCHED,"legacy response remains compatible");
        check(result("no_match",null,23.73,20.0).getDecision()==VisualDecision.NO_MATCH,"legacy no-match remains compatible");
        ScanCancellation cancellation=new ScanCancellation();
        final int[] disconnects={0};
        try{
            java.net.HttpURLConnection connection=new java.net.HttpURLConnection(new java.net.URL("http://127.0.0.1")){
                public void disconnect(){disconnects[0]++;}
                public boolean usingProxy(){return false;}
                public void connect(){}
            };
            cancellation.attach(connection);
            cancellation.cancel();
            check(disconnects[0]==1,"cancel disconnects the attached request");
            boolean rejected=false;
            try{cancellation.check();}catch(java.util.concurrent.CancellationException expected){rejected=true;}
            check(rejected,"cancelled response cannot be applied");
            rejected=false;
            try{cancellation.attach(connection);}catch(java.util.concurrent.CancellationException expected){rejected=true;}
            check(rejected,"cancel before attach is safe");
        }catch(java.net.MalformedURLException impossible){throw new AssertionError(impossible);}
        System.out.println(passed+" localization policy and cancellation checks passed");
    }
}