package com.example.file_sync_client.desktop;

import com.example.file_sync_client.FileSyncClientApplication;
import com.example.file_sync_client.SyncApplicationRunner;
import com.example.file_sync_client.entity.SyncEntry;
import com.example.file_sync_client.entity.SyncStatus;
import com.example.file_sync_client.repo.SyncEntryRepository;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.data.domain.PageRequest;
import java.net.URI;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

/** Local UI session. All real synchronization still runs through the existing Spring worker. */
final class DesktopRuntime implements AutoCloseable {
    static final Path HOME=Path.of(System.getProperty("user.home"), ".file-sync-client").toAbsolutePath().normalize();
    private final Path appHome; private final Path logOverride; private final GoogleDesktopLogin googleLogin;
    DesktopRuntime(){this(HOME);}
    DesktopRuntime(Path appHome){this(appHome,null);}
    DesktopRuntime(Path appHome,Path logOverride){this(appHome,logOverride,new GoogleDesktopLogin());}
    DesktopRuntime(Path appHome,Path logOverride,GoogleDesktopLogin googleLogin){this.appHome=appHome;this.logOverride=logOverride;this.googleLogin=googleLogin;}
    private final ExecutorService lifecycle=Executors.newSingleThreadExecutor();
    private ConfigurableApplicationContext context;
    private List<String> roots=List.of();
    private String state="STOPPED", error="";
    private boolean closing;
    record StartRequest(String server, String username, String password, String deviceId, boolean localDev, List<String> folders, Boolean google) { StartRequest { google=Boolean.TRUE.equals(google); } StartRequest(String server,String username,String password,String deviceId,boolean localDev,List<String> folders){this(server,username,password,deviceId,localDev,folders,false);} @Override public String toString(){return "StartRequest[credentials=redacted]";} }
    record FileState(String updatedAt,String root,String relativePath,String status) {}
    record Status(String state,String error,List<String> folders,Map<String,Long> counts,List<FileState> recent,int queue,boolean worker,boolean watcher,com.example.file_sync_client.file_service.UploadProgress.Snapshot activeUpload) {}
    synchronized void start(StartRequest config) {
        if(closing || !state.equals("STOPPED") && !state.equals("FAILED")) throw new IllegalStateException("Phiên đồng bộ đang hoạt động.");
        URI origin=SyncDesktop.validatedOrigin(config.server(),config.localDev());
        String username=config.google()?"":required(config.username(),"Tên đăng nhập"), device=required(config.deviceId(),"Mã thiết bị");
        if(!config.google()&&(config.password()==null || config.password().isEmpty()))throw new IllegalArgumentException("Cần nhập mật khẩu.");
        if(config.folders()==null || config.folders().isEmpty() || config.folders().size()>32)throw new IllegalArgumentException("Chọn từ 1 đến 32 thư mục.");
        List<String> selected=List.copyOf(config.folders());char[] secret=config.google()?new char[0]:config.password().toCharArray();
        state="STARTING";error="";roots=List.of();
        lifecycle.execute(()->{
            ConfigurableApplicationContext running=null;
            try{
                Path home=Files.createDirectories(appHome).toRealPath();List<Path> paths=new ArrayList<>();
                for(String folder:selected){
                    Path real=Path.of(folder).toRealPath();
                    if(!Files.isDirectory(real)||real.startsWith(home)||home.startsWith(real)||paths.stream().anyMatch(x->real.startsWith(x)||x.startsWith(real)))throw new IllegalArgumentException("Thư mục không hợp lệ hoặc trùng lặp.");
                    paths.add(real);
                }
                List<String> normalized=paths.stream().map(Path::toString).toList();
                GoogleDesktopLogin.Login google=config.google()?googleLogin.login(origin,device,this::isClosing):null;
                String profileKey=google==null?SyncDesktop.profileKey(origin,username,device):"google-"+SyncDesktop.profileKey(origin,google.userId().toString(),device);
                Path profile=Files.createDirectories(home.resolve(profileKey));
                Map<String,Object> properties=new HashMap<>();
                properties.put("file-service.url",origin.toString());properties.put("file-service.username",username);
                properties.put("file-service.password",new String(secret));properties.put("file-service.device-id",device);
                properties.put("spring.datasource.url","jdbc:sqlite:"+profile.resolve("manifest.db"));
                properties.put("logging.file.name",(logOverride==null?profile.resolve("sync.log"):logOverride).toString());
                properties.put("spring.profiles.active",config.localDev()?"dev":"");
                for(int i=0;i<normalized.size();i++)properties.put("sync.roots["+i+"]",normalized.get(i));
                StandardEnvironment env=new StandardEnvironment();env.getPropertySources().addFirst(new MapPropertySource("desktop-session",properties));
                SpringApplication app=new SpringApplication(FileSyncClientApplication.class);app.setEnvironment(env);
                app.setRegisterShutdownHook(false);app.setHeadless(false);
                if(google!=null)app.addInitializers(c->c.getBeanFactory().registerSingleton("googleSessionSeed",new com.example.file_sync_client.file_service.GoogleSessionSeed(google.tokens())));
                running=app.run();
                synchronized(this){context=running;roots=normalized;state="RUNNING";}
            }catch(Exception ex){
                if(running!=null)try{running.close();}catch(Exception ignored){}
                synchronized(this){context=null;roots=List.of();state="FAILED";error=config.google()?"Đăng nhập Google không hoàn tất. Kiểm tra máy chủ hoặc đăng nhập web bằng mật khẩu để liên kết Google trước.":"Không thể bắt đầu. Kiểm tra máy chủ, thông tin đăng nhập và quyền thư mục.";}
            }finally{Arrays.fill(secret,'\0');}
        });
    }
    private synchronized boolean isClosing(){return closing;}
    private static String required(String value,String field){if(value==null||value.isBlank()||value.length()>256)throw new IllegalArgumentException("Kiểm tra "+field);return value.trim();}
    synchronized void stop(){
        if(!state.equals("RUNNING"))throw new IllegalStateException("Chưa có phiên đồng bộ đang chạy.");
        state="STOPPING";ConfigurableApplicationContext running=context;
        lifecycle.execute(()->{
            try{running.close();synchronized(this){context=null;roots=List.of();state="STOPPED";error="";}}
            catch(Exception ex){synchronized(this){state="RUNNING";error="Không thể dừng hoàn toàn. Hãy thử lại.";}}
        });
    }
    synchronized Status status(){
        if(!state.equals("RUNNING")||context==null)return new Status(state,error,roots,Map.of(),List.of(),0,false,false,null);
        try{
            SyncEntryRepository repo=context.getBean(SyncEntryRepository.class);
            Map<String,Long> counts=new TreeMap<>();for(SyncStatus s:SyncStatus.values())counts.put(s.name(),0L);
            repo.countFilesByStatus(roots).forEach(row->counts.put(row.getStatus().name(),row.getTotal()));
            List<FileState> files=new ArrayList<>();
            for(SyncEntry e:repo.recentFiles(roots,PageRequest.of(0,100)))files.add(new FileState(e.getUpdatedAt().toString(),e.getRoot().getAbsolutePath(),e.getRelativePath(),e.getSyncStatus().name()));
            SyncApplicationRunner runner=context.getBean(SyncApplicationRunner.class);
            return new Status(state,error,roots,counts,files,context.getBean("fileChangeQueue",BlockingQueue.class).size(),runner.isWorkerRunning(),runner.isWatcherRunning(),context.getBean(com.example.file_sync_client.file_service.FileSyncWorker.class).uploadProgress());
        }catch(RuntimeException ex){return new Status(state,"Không đọc được manifest.",roots,Map.of(),List.of(),0,false,false,null);}
    }
    @Override public void close(){
        synchronized(this){if(closing)return;closing=true;}
        // Queue close after any in-flight start, so a late successful start cannot leak a worker.
        lifecycle.execute(()->{ConfigurableApplicationContext running; synchronized(this){running=context;context=null;state="STOPPED";roots=List.of();}if(running!=null)running.close();});
        lifecycle.shutdown();try{lifecycle.awaitTermination(90,TimeUnit.SECONDS);}catch(InterruptedException ex){Thread.currentThread().interrupt();}
    }
}