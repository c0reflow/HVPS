import bd.hvps.app.OsmStreets;
import bd.hvps.app.WalkingMap;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

public final class OsmReaderChecks {
    private static WalkingMap read(String lastNodeTags,String wayTags) throws Exception {
        String data="<osm><node id='1' lat='23' lon='90'/><node id='2' lat='23' lon='90.001'>"+lastNodeTags+
            "</node><node id='3' lat='24' lon='91'/><way id='10'><nd ref='1'/><nd ref='2'/><nd ref='3'/>"+
            "<tag k='highway' v='residential'/><tag k='name' v='Pilot street'/>"+wayTags+"</way></osm>";
        return OsmStreets.read(new ByteArrayInputStream(data.getBytes(StandardCharsets.UTF_8)),22.99,89.99,23.02,90.02);
    }
    private static void check(boolean ok,String label){if(!ok)throw new AssertionError(label);System.out.println("PASS "+label);}
    public static void main(String[] args) throws Exception{
        WalkingMap g=read("","");
        check(g.points.size()==2,"exclude nodes outside selected region");
        check(g.ways.get(0).name.equals("Pilot street"),"preserve OSM street label");
        check(g.route(g.points.get(1L),g.points.get(2L)).size()==2,"read routable street from XML");
        g=read("<tag k='barrier' v='wall'/>","");
        check(g.route(g.points.get(1L),g.points.get(2L)).isEmpty(),"respect tagged barrier");
        check(!read("","<tag k='access' v='private'/>").ways.get(0).walk,"exclude private roads");
        check(read("","<tag k='access' v='no'/><tag k='foot' v='yes'/>").ways.get(0).walk,"explicit pedestrian access");
        check(!read("","<tag k='oneway:foot' v='yes'/>").ways.get(0).walk,"conservative pedestrian one-way handling");
        System.out.println("7 checks passed");
    }
}
