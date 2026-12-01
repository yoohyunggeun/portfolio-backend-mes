import java.net.*;
/** Fixed local readiness probe; accepts no URL, credentials or redirects. */
public final class Healthcheck {
    public static void main(String[] args){
        int exit=1;
        if(args.length==0)try{
            HttpURLConnection connection=(HttpURLConnection)URI.create("http://127.0.0.1:8080/health/ready").toURL().openConnection();
            connection.setInstanceFollowRedirects(false);connection.setConnectTimeout(1000);connection.setReadTimeout(2500);
            try{if(connection.getResponseCode()==200)exit=0;}finally{connection.disconnect();}
        }catch(Exception ignored){}
        System.exit(exit);
    }
}
