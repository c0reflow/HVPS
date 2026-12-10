package bd.hvps.app;

import java.io.InputStream;
import java.util.*;
import javax.xml.parsers.SAXParserFactory;
import org.xml.sax.Attributes;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

/** Read only the road network inside the selected region, even for ways that extend beyond it. */
public final class OsmStreets extends DefaultHandler {
    private static final Set<String> STREETS = values("footway path steps pedestrian residential living_street service unclassified tertiary secondary primary track");
    private static final Set<String> DENIED = values("no private customers permit delivery destination agricultural forestry");
    private static final Set<String> ALLOWED = values("yes designated permissive");
    private static final Set<String> PASSABLE = values("bollard entrance cycle_barrier");
    private static Set<String> values(String names) { return new HashSet<>(Arrays.asList(names.split(" "))); }

    private final WalkingMap graph = new WalkingMap();
    private final double south, west, north, east;
    private final Map<String,String> tags = new HashMap<>();
    private Long node;
    private List<Long> references;
    private OsmStreets(double south, double west, double north, double east) {
        this.south=south; this.west=west; this.north=north; this.east=east;
    }

    public static WalkingMap read(InputStream input, double south, double west, double north, double east) throws Exception {
        OsmStreets reader = new OsmStreets(south,west,north,east);
        SAXParserFactory factory = SAXParserFactory.newInstance();
        factory.setNamespaceAware(false);
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        factory.newSAXParser().parse(input,reader);
        reader.graph.index();
        return reader.graph;
    }
    @Override public InputSource resolveEntity(String publicId, String systemId) throws SAXException {
        throw new SAXException("External XML entities are unsupported");
    }
    @Override public void startElement(String uri,String local,String name,Attributes a) {
        switch (name) {
            case "node":
                double lat=Double.parseDouble(a.getValue("lat")), lon=Double.parseDouble(a.getValue("lon"));
                if(lat>=south && lat<=north && lon>=west && lon<=east) {
                    node=Long.valueOf(a.getValue("id"));
                    graph.points.put(node,new WalkingMap.Point(lat,lon));
                }
                tags.clear(); break;
            case "way": references=new ArrayList<>(); tags.clear(); break;
            case "nd": if(references!=null) references.add(Long.valueOf(a.getValue("ref"))); break;
            case "tag": if(node!=null || references!=null)tags.put(a.getValue("k"),a.getValue("v")); break;
            default: break;
        }
    }
    @Override public void endElement(String uri,String local,String name) {
        if(name.equals("node") && node!=null) {
            String barrier=tags.get("barrier");
            if(DENIED.contains(tags.get("access")) || DENIED.contains(tags.get("foot")) ||
                (barrier!=null && !PASSABLE.contains(barrier))) graph.blocked.add(node);
            node=null;
        }
        if(name.equals("way") && references!=null) {
            String kind=tags.get("highway"),foot=tags.get("foot");
            if(kind!=null && references.size()>1) {
                boolean explicit=ALLOWED.contains(foot);
                boolean walk=(STREETS.contains(kind)||explicit) && !DENIED.contains(foot)
                    && (explicit||!DENIED.contains(tags.get("access"))) && !"yes".equals(tags.get("area"))
                    && !tags.containsKey("foot:conditional") && !tags.containsKey("access:conditional")
                    && (!tags.containsKey("oneway:foot") || "no".equals(tags.get("oneway:foot")));
                String label=tags.get("name");
                graph.ways.add(new WalkingMap.Way(references,label==null?"":label,kind,walk));
            }
            references=null;
        }
    }
}
