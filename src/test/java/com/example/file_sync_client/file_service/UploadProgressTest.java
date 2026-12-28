package com.example.file_sync_client.file_service;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class UploadProgressTest{
 @Test void exposesOnlyConfirmedBytesAndOutOfOrderParts(){
  var p=new UploadProgress("example.bin",List.of(new byte[8],new byte[8],new byte[2]));
  p.mark(1,"active");p.mark(3,"done");var s=p.snapshot();
  assertEquals(2,s.confirmedBytes());assertEquals(1,s.completedParts());assertEquals(1,s.activeParts());assertEquals(18,s.totalBytes());assertEquals(List.of("active","queued","done"),s.parts());
  p.mark(1,"done");p.mark(2,"done");p.verifying();assertEquals(18,p.snapshot().confirmedBytes());assertEquals("VERIFYING",p.snapshot().phase());assertEquals(List.of("active","queued","done"),s.parts());
 }
}
