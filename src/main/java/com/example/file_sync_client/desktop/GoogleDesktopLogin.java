package com.example.file_sync_client.desktop;
import com.example.file_sync_client.file_service.dto.AuthContracts.AuthResponse;
import com.example.file_sync_client.config.AuthDeviceId;
import com.example.file_sync_client.file_service.dto.AuthContracts.UserProfileResponse;
import java.awt.Desktop;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.util.*;
import java.util.function.BooleanSupplier;
import tools.jackson.databind.ObjectMapper;

/** Opens the system browser; only the app can exchange the approved login using its PKCE verifier. */
final class GoogleDesktopLogin {
 interface Browser {void open(URI uri)throws Exception;}
 record Login(AuthResponse tokens,UUID userId){}
 private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NEVER).build();
 private final ObjectMapper json=new ObjectMapper();
 private final Browser browser;
 GoogleDesktopLogin(){this(uri->{if(!Desktop.isDesktopSupported()||!Desktop.getDesktop().isSupported(Desktop.Action.BROWSE))throw new IllegalStateException("No browser");Desktop.getDesktop().browse(uri);});}
 GoogleDesktopLogin(Browser browser){this.browser=browser;}
 Login login(URI origin,BooleanSupplier cancelled)throws Exception{return login(origin,"local-device",cancelled);}
 Login login(URI origin,String configuredDevice,BooleanSupplier cancelled)throws Exception{
  String deviceId=AuthDeviceId.resolve(configuredDevice);
  byte[] bytes=new byte[32];new SecureRandom().nextBytes(bytes);String verifier=Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
  String challenge=Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII)));
  var begin=post(origin,"/auth/google/desktop/start",deviceId,Map.of("challenge",challenge));
  if(begin.statusCode()==429)throw new IllegalStateException("Too many authentication requests. Please retry later.");
  if(begin.statusCode()!=200)throw new IllegalStateException("Google sign-in is not available on this server.");
  String id=json.readTree(begin.body()).get("id").asString();
  if(!id.matches("[A-Za-z0-9_-]{43}"))throw new IllegalStateException("Invalid Google login session.");
  browser.open(origin.resolve("/auth/google/desktop/browser?flow="+id));
  Instant deadline=Instant.now().plusSeconds(300);
  while(Instant.now().isBefore(deadline)&&!cancelled.getAsBoolean()){
   var exchange=post(origin,"/auth/google/desktop/exchange",deviceId,Map.of("id",id,"verifier",verifier));
   if(exchange.statusCode()==202){Thread.sleep(3000);continue;}
   if(exchange.statusCode()==429)throw new IllegalStateException("Too many authentication requests. Please retry later.");
   if(exchange.statusCode()==409)throw new IllegalStateException("Existing account: sign in to the web app using its password and link Google first.");
   if(exchange.statusCode()!=200)throw new IllegalStateException("Google login failed or expired.");
   AuthResponse auth=json.readValue(exchange.body(),AuthResponse.class);
   if(auth.accessToken()==null||auth.refreshToken()==null||auth.accessToken().isBlank()||auth.refreshToken().isBlank())throw new IllegalStateException("Missing session tokens.");
   var profile=http.send(HttpRequest.newBuilder(origin.resolve("/users/me")).timeout(Duration.ofSeconds(20)).header("Authorization","Bearer "+auth.accessToken()).header("X-Device-Id",deviceId).GET().build(),HttpResponse.BodyHandlers.ofString());
   if(profile.statusCode()!=200)throw new IllegalStateException("Cannot verify Google account.");
   var user=json.readValue(profile.body(),UserProfileResponse.class);
   if(user.id()==null)throw new IllegalStateException("Missing user ID.");
   return new Login(auth,user.id());
  }
  throw new IllegalStateException("Google sign-in timed out.");
 }
 private HttpResponse<String> post(URI origin,String path,String deviceId,Map<String,String> body)throws Exception{
  return http.send(HttpRequest.newBuilder(origin.resolve(path)).timeout(Duration.ofSeconds(20)).header("Content-Type","application/json").header("X-Device-Id",deviceId).POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build(),HttpResponse.BodyHandlers.ofString());
 }
}