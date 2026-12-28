package com.example.file_sync_client.desktop;

import com.sun.net.httpserver.*;
import tools.jackson.databind.ObjectMapper;
import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Loopback-only, random-port React desktop host. It never exposes the worker to the LAN. */
public final class ReactDesktop implements AutoCloseable {
    private final HttpServer http;
    private final ExecutorService requests=Executors.newFixedThreadPool(4);
    private final DesktopRuntime runtime;
    private final ObjectMapper json=new ObjectMapper();
    private final AtomicBoolean picking=new AtomicBoolean(), closed=new AtomicBoolean();
    private final String token;
    private final String origin;
    private FileChannel instanceChannel;
    private FileLock instanceLock;
    private TrayIcon tray;
    ReactDesktop() throws IOException { this(new DesktopRuntime()); }
    ReactDesktop(DesktopRuntime runtime) throws IOException {
        this.runtime=runtime;
        byte[] random=new byte[32];new SecureRandom().nextBytes(random);
        token=Base64.getUrlEncoder().withoutPadding().encodeToString(random);
        http=HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"),0),0);
        origin="http://127.0.0.1:"+http.getAddress().getPort();
        http.setExecutor(requests);http.createContext("/",this::handle);http.start();
    }
    String url(){return origin+"/#"+token;}
    String token(){return token;}
    String origin(){return origin;}
    public static void launch(boolean noBrowser) {
        ReactDesktop app=null;
        try{
            app=new ReactDesktop();ReactDesktop active=app;
            Runtime.getRuntime().addShutdownHook(new Thread(active::close,"desktop-shutdown"));
            if(noBrowser){System.out.println("DESKTOP_PREVIEW "+active.url());return;}
            Path home=Files.createDirectories(DesktopRuntime.HOME);
            active.instanceChannel=FileChannel.open(home.resolve("desktop-ui.lock"),StandardOpenOption.CREATE,StandardOpenOption.WRITE);
            active.instanceLock=active.instanceChannel.tryLock();
            if(active.instanceLock==null)throw new IOException("Relay desktop already running; reopen it using the tray.");
            active.openWindow();active.addTray();
        }catch(IOException|RuntimeException failure){if(app!=null)app.close();throw new IllegalStateException("Không mở được Relay desktop. Nếu đã chạy, hãy mở lại từ khay hệ thống.",failure);}
    }
    private void openWindow() throws IOException{
        String[] candidates={System.getenv("ProgramFiles(x86)")+"/Microsoft/Edge/Application/msedge.exe",System.getenv("ProgramFiles")+"/Google/Chrome/Application/chrome.exe"};
        for(String candidate:candidates){
            if(Files.isRegularFile(Path.of(candidate))){
                Path profile=Files.createDirectories(DesktopRuntime.HOME.resolve("react-shell"));
                try{
                    new ProcessBuilder(candidate,"--app="+url(),"--user-data-dir="+profile,"--no-first-run","--no-default-browser-check","--disable-background-mode")
                        .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start();return;
                }catch(IOException ignored){}
            }
        }
        if(Desktop.isDesktopSupported()&&Desktop.getDesktop().isSupported(Desktop.Action.BROWSE))Desktop.getDesktop().browse(URI.create(url()));
        else throw new IOException("No supported browser");
    }
    private void addTray(){
        if(!SystemTray.isSupported())return;
        try{
            BufferedImage img=new BufferedImage(32,32,BufferedImage.TYPE_INT_ARGB);
            Graphics2D g=img.createGraphics();g.setColor(new Color(0x17221d));g.fillRoundRect(0,0,32,32,9,9);g.setColor(new Color(0xd7ff63));g.setFont(new Font("SansSerif",Font.BOLD,23));g.drawString("R",8,24);g.dispose();
            PopupMenu menu=new PopupMenu();MenuItem open=new MenuItem("Open Relay");MenuItem exit=new MenuItem("Exit Relay");
            open.addActionListener(event->{try{openWindow();}catch(IOException ignored){}});exit.addActionListener(event->new Thread(()->{close();System.exit(0);},"desktop-tray-exit").start());
            menu.add(open);menu.add(exit);tray=new TrayIcon(img,"Relay Desktop",menu);tray.setImageAutoSize(true);
            tray.addActionListener(event->{try{openWindow();}catch(IOException ignored){}});SystemTray.getSystemTray().add(tray);
        }catch(AWTException|RuntimeException ignored){tray=null;}
    }
    private void handle(HttpExchange ex) throws IOException {
        try{
            ex.getResponseHeaders().set("Cache-Control","no-store");ex.getResponseHeaders().set("X-Content-Type-Options","nosniff");
            ex.getResponseHeaders().set("Referrer-Policy","no-referrer");ex.getResponseHeaders().set("X-Frame-Options","DENY");
            ex.getResponseHeaders().set("Content-Security-Policy","default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self' data:; font-src 'self'; connect-src 'self'; base-uri 'none'; frame-ancestors 'none'; form-action 'none'");
            if(!("127.0.0.1:"+http.getAddress().getPort()).equals(ex.getRequestHeaders().getFirst("Host"))){reply(ex,403,Map.of("message","Forbidden"));return;}
            String path=ex.getRequestURI().getPath(), method=ex.getRequestMethod();
            if(!path.startsWith("/api/")){
                if(!method.equals("GET")){reply(ex,405,Map.of("message","Method not allowed"));return;}
                asset(ex,path);return;
            }
            String supplied=ex.getRequestHeaders().getFirst("X-Relay-Desktop");
            if(supplied==null||!MessageDigest.isEqual(token.getBytes(StandardCharsets.US_ASCII),supplied.getBytes(StandardCharsets.US_ASCII))){reply(ex,403,Map.of("message","Phiên desktop không hợp lệ."));return;}
            if(!method.equals("GET")&&(!method.equals("POST")||!origin.equals(ex.getRequestHeaders().getFirst("Origin")))){reply(ex,403,Map.of("message","Forbidden"));return;}
            if(path.equals("/api/status")&&method.equals("GET"))reply(ex,200,runtime.status());
            else if(path.equals("/api/start")&&method.equals("POST")){
                if(!String.valueOf(ex.getRequestHeaders().getFirst("Content-Type")).startsWith("application/json")){reply(ex,415,Map.of("message","JSON required"));return;}
                byte[] body=ex.getRequestBody().readNBytes(32769);
                if(body.length>32768){reply(ex,413,Map.of("message","Yêu cầu quá lớn"));return;}
                DesktopRuntime.StartRequest config;try{config=json.readValue(body,DesktopRuntime.StartRequest.class);}catch(RuntimeException invalid){reply(ex,400,Map.of("message","JSON cấu hình không hợp lệ."));return;}
                if(config==null){reply(ex,400,Map.of("message","Thiếu cấu hình."));return;}runtime.start(config);reply(ex,202,Map.of("ok",true));
            }else if(path.equals("/api/stop")&&method.equals("POST")){runtime.stop();reply(ex,202,Map.of("ok",true));}
            else if(path.equals("/api/folder")&&method.equals("POST"))reply(ex,200,Map.of("folder",chooseFolder()));
            else if(path.equals("/api/exit")&&method.equals("POST")){
                reply(ex,200,Map.of("ok",true));new Thread(()->{close();System.exit(0);},"desktop-exit").start();
            }else reply(ex,404,Map.of("message","Không tìm thấy."));
        }catch(IllegalArgumentException|IllegalStateException exn){reply(ex,400,Map.of("message","Cấu hình không hợp lệ hoặc thao tác chưa sẵn sàng."));}
        catch(Exception exn){reply(ex,500,Map.of("message","Lỗi xử lý yêu cầu desktop."));}
        finally{ex.close();}
    }
    private String chooseFolder() throws Exception {
        if(!picking.compareAndSet(false,true))throw new IllegalStateException();
        try{
            String[] result={""};
            SwingUtilities.invokeAndWait(()->{JFileChooser chooser=new JFileChooser();chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
                if(chooser.showOpenDialog(null)==JFileChooser.APPROVE_OPTION)result[0]=chooser.getSelectedFile().toPath().toAbsolutePath().normalize().toString();});
            return result[0];
        }finally{picking.set(false);}
    }
    private void asset(HttpExchange ex,String path)throws IOException{
        String name=path.equals("/")?"index.html":path.startsWith("/")?path.substring(1):path;
        if(!name.equals("index.html")&&!name.matches("assets/[a-zA-Z0-9_.-]+\\.(js|css)")){reply(ex,404,Map.of("message","Not found"));return;}
        try(InputStream in=getClass().getResourceAsStream("/desktop-ui/"+name)){
            if(in==null){reply(ex,404,Map.of("message","Build UI first"));return;}
            String type=name.endsWith(".html")?"text/html; charset=utf-8":name.endsWith(".css")?"text/css":"text/javascript";
            byte[] bytes=in.readAllBytes();ex.getResponseHeaders().set("Content-Type",type);ex.sendResponseHeaders(200,bytes.length);ex.getResponseBody().write(bytes);
        }
    }
    private void reply(HttpExchange ex,int code,Object value)throws IOException{
        byte[] bytes=json.writeValueAsBytes(value);ex.getResponseHeaders().set("Content-Type","application/json; charset=utf-8");ex.sendResponseHeaders(code,bytes.length);ex.getResponseBody().write(bytes);
    }
    @Override public void close(){if(!closed.compareAndSet(false,true))return;http.stop(0);runtime.close();requests.shutdownNow();if(tray!=null)SystemTray.getSystemTray().remove(tray);try{if(instanceLock!=null)instanceLock.release();if(instanceChannel!=null)instanceChannel.close();}catch(IOException ignored){}}
}