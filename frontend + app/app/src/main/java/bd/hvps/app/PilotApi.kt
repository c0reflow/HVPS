package bd.hvps.app

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.UUID
import java.io.ByteArrayOutputStream

class PilotApi(input:String){
    val base=input.trim().trimEnd('/')
    init {
        val uri=URI(base)
        val parts=uri.host.orEmpty().split('.').map{it.toIntOrNull()}
        val local=parts.size==4 && parts.all{it!=null && it in 0..255} &&
            (parts[0]==10 || parts[0]==127 || parts[0]==192 && parts[1]==168 || parts[0]==172 && parts[1] in 16..31)
        require(uri.host!=null && uri.userInfo==null && uri.query==null && uri.fragment==null && uri.path.isNullOrEmpty() &&
            (uri.scheme=="https" || uri.scheme=="http" && local)){"Enter an HTTPS origin or a private LAN IPv4 address"}
    }
    fun request(path:String,method:String="GET",body:ByteArray?=null,
                type:String="application/json",token:String?=null):JSONObject{
        val conn=URL(base+path).openConnection() as HttpURLConnection
        try{
            conn.instanceFollowRedirects=false;conn.connectTimeout=5000;conn.readTimeout=10000
            conn.requestMethod=method;conn.setRequestProperty("Accept","application/json")
            if(token!=null)conn.setRequestProperty("Authorization","Bearer "+token)
            if(body!=null){conn.doOutput=true;conn.setRequestProperty("Content-Type",type);conn.setFixedLengthStreamingMode(body.size);conn.outputStream.use{it.write(body)}}
            val code=conn.responseCode
            require(code in 200..299){"Service returned HTTP "+code}
            if(code==204)return JSONObject()
            val out=ByteArrayOutputStream()
            conn.inputStream.use{input->val buf=ByteArray(4096);while(true){val n=input.read(buf);if(n<0)break;require(out.size()+n<=65536){"Response too large"};out.write(buf,0,n)}}
            return JSONObject(out.toString("UTF-8"))
        }finally{conn.disconnect()}
    }
    fun localize(image:ByteArray,fix:Point?,accuracy:Double?):JSONObject{
        val id=UUID.randomUUID().toString();val boundary="hvps-"+id
        val out=ByteArrayOutputStream(image.size+1024)
        fun text(s:String){out.write(s.toByteArray(Charsets.UTF_8))}
        fun field(name:String,value:String){text("--"+boundary+"\r\nContent-Disposition: form-data; name=\""+name+"\"\r\n\r\n"+value+"\r\n")}
        field("requestId",id)
        if(fix!=null){field("lat",fix.lat.toString());field("lon",fix.lon.toString());accuracy?.let{field("accuracyM",it.toString())}}
        text("--"+boundary+"\r\nContent-Disposition: form-data; name=\"image\"; filename=\"scan.jpg\"\r\nContent-Type: image/jpeg\r\n\r\n")
        out.write(image);text("\r\n--"+boundary+"--\r\n")
        val result=request("/v1/localize","POST",out.toByteArray(),"multipart/form-data; boundary="+boundary)
        require(result.getString("requestId")==id){"Mismatched scan response"};return result
    }
}
