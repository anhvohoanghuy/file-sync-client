package com.example.file_sync_client.file_service.client;
import com.example.file_sync_client.config.FileServiceProperties;
import feign.RequestTemplate;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
class AuthDeviceHeaderTest {
 @Test void authAndIdentityGetDeviceHeaderButFileUploadDoesNotChangeDevice() {
  var interceptor=new FileServiceFeignConfiguration().authDeviceHeader(new FileServiceProperties("user","password","our-device"));
  var auth=new RequestTemplate();auth.uri("/auth/login");interceptor.apply(auth);
  assertThat(auth.headers().get("X-Device-Id")).containsExactly("our-device");
  var me=new RequestTemplate();me.uri("/users/me");interceptor.apply(me);
  assertThat(me.headers().get("X-Device-Id")).containsExactly("our-device");
  var file=new RequestTemplate();file.uri("/files/uploads");file.header("X-Device-Id","existing-upload-device");interceptor.apply(file);
  assertThat(file.headers().get("X-Device-Id")).containsExactly("existing-upload-device");
 }
}
