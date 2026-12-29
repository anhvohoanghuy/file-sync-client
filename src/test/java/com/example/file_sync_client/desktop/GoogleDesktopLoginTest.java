package com.example.file_sync_client.desktop;
import com.sun.net.httpserver.HttpServer;
import com.example.file_sync_client.file_service.GoogleSessionSeed;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;
class GoogleDesktopLoginTest {
 @Test void browserRelayUsesPkceWithoutTokensInUrl() throws Exception {
  var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
  var challenge=new AtomicReference<String>();var opened=new AtomicBoolean();String id="A".repeat(43);
  UUID expected=UUID.randomUUID();var mapper=new ObjectMapper();
  server.createContext("/auth/google/desktop/start",e->{assertEquals("test-desktop-id",e.getRequestHeaders().getFirst("X-Device-Id"));challenge.set(mapper.readTree(e.getRequestBody().readAllBytes()).get("challenge").asString());reply(e,200,"{\"id\":\""+id+"\"}");});
  server.createContext("/auth/google/desktop/exchange",e->{
   assertEquals("test-desktop-id",e.getRequestHeaders().getFirst("X-Device-Id"));var data=mapper.readTree(e.getRequestBody().readAllBytes());
   try {
    String actual=Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(data.get("verifier").asString().getBytes(StandardCharsets.US_ASCII)));
    assertEquals(challenge.get(),actual);assertEquals(id,data.get("id").asString());assertTrue(opened.get());
    reply(e,200,"{\"accessToken\":\"access\",\"refreshToken\":\"refresh\",\"tokenType\":\"Bearer\",\"accessExpiresIn\":900000,\"refreshExpiresIn\":604800000}");
   }catch(Exception ex){reply(e,500,"{}");}
  });
  server.createContext("/users/me",e->{assertEquals("Bearer access",e.getRequestHeaders().getFirst("Authorization"));assertEquals("test-desktop-id",e.getRequestHeaders().getFirst("X-Device-Id"));reply(e,200,"{\"id\":\""+expected+"\",\"name\":\"Reader\",\"email\":\"reader@example.test\",\"emailVerified\":true,\"roles\":[\"USER\"]}");});
  server.start();
  try {
   URI origin=URI.create("http://127.0.0.1:"+server.getAddress().getPort());
   var login=new GoogleDesktopLogin(uri->{assertEquals(origin.resolve("/auth/google/desktop/browser?flow="+id),uri);opened.set(true);}).login(origin,"test-desktop-id",()->false);
   assertEquals(expected,login.userId());assertEquals("access",login.tokens().accessToken());
   var seed=new GoogleSessionSeed(login.tokens());assertEquals("access",seed.take().accessToken());assertThrows(IllegalStateException.class,seed::take);
  } finally {server.stop(0);}
 }
 private void reply(com.sun.net.httpserver.HttpExchange e,int status,String value) throws java.io.IOException{byte[] b=value.getBytes(StandardCharsets.UTF_8);e.getResponseHeaders().set("Content-Type","application/json");e.sendResponseHeaders(status,b.length);e.getResponseBody().write(b);e.close();}
}