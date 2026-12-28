package com.example.file_sync_client.desktop;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.ObjectMapper;
import java.net.*;
import java.net.http.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.time.Duration;
import static org.assertj.core.api.Assertions.*;
class ReactDesktopTests {
 @TempDir Path temp;
 final HttpClient client=HttpClient.newHttpClient();
 final ObjectMapper json=new ObjectMapper();
 @Test void servesReactAndProtectsLocalEndpoints() throws Exception {
  try(ReactDesktop app=new ReactDesktop(new DesktopRuntime(temp.resolve("state"),Path.of("target","react-runtime-test.log").toAbsolutePath()))){
   var page=client.send(HttpRequest.newBuilder(URI.create(app.origin()+"/")).build(),HttpResponse.BodyHandlers.ofString());
   assertThat(page.statusCode()).isEqualTo(200);assertThat(page.body()).contains("Relay","/assets/");assertThat(page.headers().firstValue("Content-Security-Policy")).isPresent();
   var noToken=request(app,"GET","status",null,null,null);assertThat(noToken.statusCode()).isEqualTo(403);
   assertThat(request(app,"POST","stop",app.token(),"https://example.test","{}").statusCode()).isEqualTo(403);
   var status=request(app,"GET","status",app.token(),null,null);assertThat(status.statusCode()).isEqualTo(200);assertThat(json.readTree(status.body()).get("state").asString()).isEqualTo("STOPPED");
   assertThat(request(app,"POST","start",app.token(),app.origin(),"{}").statusCode()).isEqualTo(400);
  }
 }
 @Test void googleStartsRealWorkerWithoutPasswordUsingVerifiedSession() throws Exception {
  List<String> paths=new CopyOnWriteArrayList<>();
  var opened=new java.util.concurrent.atomic.AtomicBoolean();
  HttpServer backend=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
  backend.createContext("/",ex->{
   String path=ex.getRequestURI().getPath();paths.add(path);ex.getRequestBody().readAllBytes();
   String response=switch(path){
    case "/auth/google/desktop/start" -> "{\"id\":\""+("A".repeat(43))+"\"}";
    case "/auth/google/desktop/exchange" -> opened.get()?"{\"accessToken\":\"google-access\",\"refreshToken\":\"google-refresh\",\"tokenType\":\"Bearer\",\"accessExpiresIn\":900000,\"refreshExpiresIn\":3600000}":"";
    case "/users/me" -> "{\"id\":\"00000000-0000-0000-0000-000000000002\",\"name\":\"Google\",\"email\":\"google@example.test\",\"emailVerified\":true,\"roles\":[\"USER\"]}";
    default -> "";
   };byte[] b=response.getBytes(java.nio.charset.StandardCharsets.UTF_8);
   if(path.equals("/auth/logout"))ex.sendResponseHeaders(204,-1);
   else if(response.isEmpty())ex.sendResponseHeaders(404,-1);
   else{ex.getResponseHeaders().set("Content-Type","application/json");ex.sendResponseHeaders(200,b.length);ex.getResponseBody().write(b);}ex.close();
  });backend.start();
  try(ReactDesktop app=new ReactDesktop(new DesktopRuntime(temp.resolve("google-state"),Path.of("target","react-google-runtime-test.log").toAbsolutePath(),new GoogleDesktopLogin(uri->{assertThat(uri.getPath()).isEqualTo("/auth/google/desktop/browser");opened.set(true);})))) {
   Path folder=Files.createDirectories(temp.resolve("google-folder"));
   String body=json.writeValueAsString(Map.of("server","http://127.0.0.1:"+backend.getAddress().getPort(),"username","","password","","deviceId","test","localDev",true,"folders",List.of(folder.toString()),"google",true));
   assertThat(request(app,"POST","start",app.token(),app.origin(),body).statusCode()).isEqualTo(202);
   var running=waitState(app,"RUNNING");assertThat(running.get("worker").asBoolean()).isTrue();assertThat(running.get("watcher").asBoolean()).isTrue();
   assertThat(paths).contains("/auth/google/desktop/start","/auth/google/desktop/exchange","/users/me").doesNotContain("/auth/login");
   assertThat(request(app,"POST","stop",app.token(),app.origin(),"{}").statusCode()).isEqualTo(202);waitState(app,"STOPPED");
  }finally{backend.stop(0);}
 }
 @Test void startsAndStopsRealWorkerUsingIsolatedManifest() throws Exception {
  List<String> paths=new CopyOnWriteArrayList<>();HttpServer backend=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
  backend.createContext("/",ex->{
   String path=ex.getRequestURI().getPath();paths.add(path);ex.getRequestBody().readAllBytes();
   String response=switch(path){
    case "/auth/login" -> "{\"accessToken\":\"demo\",\"refreshToken\":\"demo-refresh\",\"tokenType\":\"Bearer\",\"accessExpiresIn\":300000,\"refreshExpiresIn\":3600000}";
    case "/users/me" -> "{\"id\":\"00000000-0000-0000-0000-000000000001\",\"name\":\"Demo\",\"email\":\"demo@example.test\",\"emailVerified\":true,\"roles\":[\"USER\"]}";
    default -> "";
   };byte[] b=response.getBytes(java.nio.charset.StandardCharsets.UTF_8);
   if(path.equals("/auth/logout"))ex.sendResponseHeaders(204,-1);
   else if(response.isEmpty())ex.sendResponseHeaders(404,-1);
   else{ex.getResponseHeaders().set("Content-Type","application/json");ex.sendResponseHeaders(200,b.length);ex.getResponseBody().write(b);}ex.close();
  });backend.start();
  try(ReactDesktop app=new ReactDesktop(new DesktopRuntime(temp.resolve("state"),Path.of("target","react-runtime-test.log").toAbsolutePath()))){
   Path folder=Files.createDirectories(temp.resolve("folder"));
   String body=json.writeValueAsString(Map.of("server","http://127.0.0.1:"+backend.getAddress().getPort(),"username","demo","password","demo-pass","deviceId","test","localDev",true,"folders",List.of(folder.toString())));
   assertThat(request(app,"POST","start",app.token(),app.origin(),body).statusCode()).isEqualTo(202);
   var running=waitState(app,"RUNNING");assertThat(running.get("worker").asBoolean()).isTrue();assertThat(running.get("watcher").asBoolean()).isTrue();
   assertThat(running.get("folders").size()).isEqualTo(1);assertThat(paths).contains("/auth/login","/users/me");
   assertThat(request(app,"POST","stop",app.token(),app.origin(),"{}").statusCode()).isEqualTo(202);
   waitState(app,"STOPPED");assertThat(paths).contains("/auth/logout");
  }finally{backend.stop(0);}
 }
 private tools.jackson.databind.JsonNode waitState(ReactDesktop app,String want)throws Exception{
  long deadline=System.nanoTime()+Duration.ofSeconds(80).toNanos();tools.jackson.databind.JsonNode last=null;
  while(System.nanoTime()<deadline){
   last=json.readTree(request(app,"GET","status",app.token(),null,null).body());
   if(last.get("state").asString().equals(want))return last;
   if(last.get("state").asString().equals("FAILED"))throw new AssertionError(last.toString());
   Thread.sleep(250);
  }throw new AssertionError("Timeout: "+last);
 }
 private HttpResponse<String> request(ReactDesktop app,String method,String path,String token,String origin,String body)throws Exception{
  var b=HttpRequest.newBuilder(URI.create(app.origin()+"/api/"+path));if(token!=null)b.header("X-Relay-Desktop",token);if(origin!=null)b.header("Origin",origin);if(body!=null)b.header("Content-Type","application/json");return client.send(b.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(body)).build(),HttpResponse.BodyHandlers.ofString());
 }
}