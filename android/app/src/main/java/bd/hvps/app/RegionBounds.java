package bd.hvps.app;

public final class RegionBounds {
    public final double south,west,north,east;
    public RegionBounds(double south,double west,double north,double east){
        if(Double.isNaN(south)||Double.isNaN(west)||Double.isNaN(north)||Double.isNaN(east) ||
            south< -90 || north>90 || west< -180 || east>180 || south>=north || west>=east)
            throw new IllegalArgumentException("Invalid selected region");
        this.south=south;this.west=west;this.north=north;this.east=east;
    }
    public WalkingMap.Point getCenter(){return new WalkingMap.Point((south+north)/2,(west+east)/2);}
    public boolean contains(WalkingMap.Point p){return p.lat>=south&&p.lat<=north&&p.lon>=west&&p.lon<=east;}
    public static RegionBounds around(WalkingMap.Point center,double radius){
        if(radius<100 || radius>1000 || Math.abs(center.lat)>84)throw new IllegalArgumentException("Select a small walking area");
        double latitude=radius/111195,longitude=latitude/Math.cos(Math.toRadians(center.lat));
        return new RegionBounds(Math.max(-90,center.lat-latitude),Math.max(-180,center.lon-longitude),Math.min(90,center.lat+latitude),Math.min(180,center.lon+longitude));
    }
}
