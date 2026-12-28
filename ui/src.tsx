import React, {useEffect,useState,useCallback} from "react";
import {createRoot} from "react-dom/client";
import "./relay-theme.css";
import "./desktop.css";
type FileState={updatedAt:string;root:string;relativePath:string;status:string};
type ActiveUpload={file:string;totalBytes:number;confirmedBytes:number;completedParts:number;activeParts:number;totalParts:number;phase:string;parts:string[]};
type Status={state:string;error:string;folders:string[];counts:Record<string,number>;recent:FileState[];queue:number;worker:boolean;watcher:boolean;activeUpload?:ActiveUpload|null};
const empty:Status={state:"STOPPED",error:"",folders:[],counts:{},recent:[],queue:0,worker:false,watcher:false};
const labels:Record<string,string>={STOPPED:"Đã dừng",STARTING:"Đang khởi động",STOPPING:"Đang dừng",RUNNING:"Đang đồng bộ",FAILED:"Thất bại",SYNCED:"Hoàn tất",PENDING:"Đang chờ",UNKNOWN:"Chưa xác định",UNSUPPORTED:"Không hỗ trợ",PENDING_DELETE:"Chờ xử lý xóa"};
const hash=location.hash.slice(1);if(hash){sessionStorage.setItem("relay.desktop",hash);history.replaceState(null,"",location.pathname)}
const token=sessionStorage.getItem("relay.desktop")||"";
async function api<T>(route:string,body?:unknown):Promise<T>{
 const response=await fetch("/api/"+route,{method:body===undefined?"GET":"POST",headers:{"X-Relay-Desktop":token,...(body===undefined?{}:{"Content-Type":"application/json"})},...(body===undefined?{}:{body:JSON.stringify(body)})});
 const value=await response.json();if(!response.ok)throw new Error(value.message||"Không thể xử lý yêu cầu.");return value;
}
function CurrentUpload({upload}:{upload:ActiveUpload}){
 const groups=Math.min(upload.totalParts,40);
 const display=Array.from({length:groups},(_,i)=>{const from=Math.floor(i*upload.totalParts/groups),to=Math.floor((i+1)*upload.totalParts/groups);let parts=upload.parts.slice(from,to);return {from:from+1,to,count:to-from,done:parts.filter(x=>x==="done").length,active:parts.filter(x=>x==="active").length,failed:parts.includes("failed")}});
 const percent=upload.totalBytes?Math.floor(upload.confirmedBytes/upload.totalBytes*100):0;
 const mb=(n:number)=>(n/1048576).toLocaleString("vi-VN",{maximumFractionDigits:1})+" MiB";
 return <section className="upload-card desktop-card current-upload"><div className="section-heading"><div><p className="eyebrow">ĐANG TẢI FILE</p><h2 title={upload.file}>{upload.file}</h2></div><span className="chunk-pill">{upload.phase==="VERIFYING"?"Đang ghép / xác minh":upload.activeParts+" luồng"}</span></div>
 <div className="desktop-part-track" role="progressbar" aria-valuenow={percent} aria-valuemin={0} aria-valuemax={100}>{display.map(x=><span key={x.from} className={x.failed?"part failed":x.active?"part active":"part"} style={{flexGrow:x.count}} title={"Part "+x.from+"–"+x.to+": "+x.done+" hoàn tất, "+x.active+" đang tải"}><i style={{width:x.done/x.count*100+"%"}}/></span>)}</div>
 <div className="desktop-part-meta"><span>{upload.completedParts}/{upload.totalParts} part xác nhận · {mb(upload.confirmedBytes)}/{mb(upload.totalBytes)}</span><strong>{percent}% dữ liệu</strong></div></section>
}
function App(){
 const [view,setView]=useState("overview"),[status,setStatus]=useState(empty),[connected,setConnected]=useState(false),[error,setError]=useState(""),[busy,setBusy]=useState(false),[exited,setExited]=useState(false);
 const [google,setGoogle]=useState(false),[server,setServer]=useState("https://localhost:8080"),[username,setUsername]=useState(""),[password,setPassword]=useState(""),[device,setDevice]=useState("local-device"),[localDev,setLocalDev]=useState(false),[folders,setFolders]=useState<string[]>([]),[folder,setFolder]=useState(""),[filter,setFilter]=useState("*"),[search,setSearch]=useState("");
 const running=status.state==="RUNNING", transitional=status.state==="STARTING"||status.state==="STOPPING", locked=running||transitional||busy, count=(s:string)=>status.counts[s]||0, total=Object.values(status.counts).reduce((a,b)=>a+b,0), pct=total?Math.round(count("SYNCED")/total*100):0;
 const refresh=useCallback(async()=>{try{const x=await api<Status>("status");setStatus(x);setConnected(true);if(x.folders.length)setFolders(x.folders)}catch(e){setConnected(false);if(!exited)setError(e instanceof Error?e.message:"Không thể kết nối desktop.")}},[exited]);
 useEffect(()=>{if(exited)return;void refresh();const timer=setInterval(refresh,1800);return()=>clearInterval(timer)},[refresh,exited]);
 function add(path:string){const clean=path.trim();if(clean)setFolders(old=>old.includes(clean)?old:[...old,clean]);setFolder("")}
 async function action(fn:()=>Promise<void>){setBusy(true);setError("");try{await fn()}catch(e){setError(e instanceof Error?e.message:"Lỗi desktop.")}finally{setBusy(false)}}
 async function start(){if((!google&&(!username.trim()||!password))||!folders.length){setError("Nhập thông tin đăng nhập và chọn ít nhất một thư mục.");return}
  if(!confirm("Bắt đầu tải file từ các thư mục đã chọn lên máy chủ "+server+"?"))return;
  await action(async()=>{await api("start",{server,username:google?"":username,password:google?"":password,deviceId:device,localDev,folders,google});setPassword("");await refresh()})}
 async function stop(){await action(async()=>{await api("stop",{});await refresh()})}
 async function choose(){await action(async()=>{const f=await api<{folder:string}>("folder",{});if(f.folder)add(f.folder)})}
 async function exit(){if(!confirm("Dừng đồng bộ (nếu đang chạy) và đóng Relay desktop?"))return;await action(async()=>{await api("exit",{});setExited(true);sessionStorage.removeItem("relay.desktop")})}
 const rows=status.recent.filter(f=>(filter==="*"||f.status===filter)&&(!search||[f.root,f.relativePath].join(" ").toLowerCase().includes(search.toLowerCase())));
 function chip(s:string){return <span className={"status-chip "+(s==="FAILED"?"bad":s==="SYNCED"?"":"neutral")}>{labels[s]||s}</span>}
 const nav=[["overview","▰","Tổng quan"],["folders","▱","Thư mục"],["activity","◷","Hoạt động"],["settings","⚙","Kết nối"]] as const;
 if(exited)return <main className="workspace"><h1>Đã đóng Relay desktop</h1><p>Bạn có thể đóng cửa sổ này.</p></main>;
 const config=<section className="upload-card desktop-card"><div className="section-heading"><div><p className="eyebrow">CẤU HÌNH</p><h2>Kết nối và tài khoản</h2></div></div>
 <label className="desktop-field">API server<input disabled={locked} value={server} onChange={e=>setServer(e.target.value)}/></label>
 <label className="desktop-field"><input type="checkbox" checked={google} disabled={locked} onChange={e=>{setGoogle(e.target.checked);setPassword("")}}/> Đăng nhập Google qua trình duyệt</label>
 {!google&&<><label className="desktop-field">Tên đăng nhập<input disabled={locked} value={username} autoComplete="username" onChange={e=>setUsername(e.target.value)}/></label>
 <label className="desktop-field">Mật khẩu<input disabled={locked} type="password" value={password} autoComplete="off" onChange={e=>setPassword(e.target.value)}/></label></>}
 <label className="desktop-field">Mã thiết bị<input disabled={locked} value={device} onChange={e=>setDevice(e.target.value)}/></label>
 <label className="desktop-check"><input disabled={locked} type="checkbox" checked={localDev} onChange={e=>setLocalDev(e.target.checked)}/> Cho phép HTTP localhost (chỉ phát triển)</label>
 <p className="desktop-note">Thông tin đăng nhập không được lưu vào trình duyệt. Google mở trình duyệt hệ thống; tài khoản local giữ nguyên cách đăng nhập.</p></section>;
 const folderPanel=<section className="upload-card desktop-card"><div className="section-heading"><div><p className="eyebrow">NGUỒN DỮ LIỆU</p><h2>Thư mục đồng bộ</h2></div><span className="chunk-pill">{folders.length} thư mục</span></div>
 <div className="folder-list">{folders.length?folders.map(f=><div className="folder-item" key={f}><span className="folder-icon">▰</span><span>{f}</span><button className="secondary-button" disabled={locked} onClick={()=>setFolders(old=>old.filter(x=>x!==f))}>Bỏ</button></div>):<div className="desktop-empty">Chưa chọn thư mục nào.</div>}</div>
 <div className="folder-input"><input aria-label="Đường dẫn thư mục" placeholder="Đường dẫn tuyệt đối" disabled={locked} value={folder} onChange={e=>setFolder(e.target.value)} onKeyDown={e=>{if(e.key==="Enter")add(folder)}}/><button className="secondary-button" disabled={locked||!folder.trim()} onClick={()=>add(folder)}>Thêm</button></div>
 <button className="secondary-button" disabled={locked||!connected} onClick={choose}>＋ Chọn thư mục trên máy</button><p className="desktop-note">Theo dõi tự động các file trong thư mục đã chọn. Không tự xóa file cloud khi bạn xóa file cục bộ.</p></section>;
 const activity=<section className="upload-card desktop-card span-all"><div className="section-heading"><div><p className="eyebrow">NHẬT KÝ CỤC BỘ</p><h2>100 file gần nhất</h2></div><button className="secondary-button" disabled={!connected} onClick={refresh}>↻ Làm mới</button></div><div className="desktop-actions"><input className="desktop-filter" placeholder="Tìm file..." value={search} onChange={e=>setSearch(e.target.value)}/><select className="desktop-filter" value={filter} onChange={e=>setFilter(e.target.value)}><option value="*">Mọi trạng thái</option>{["SYNCED","PENDING","FAILED","UNKNOWN","UNSUPPORTED","PENDING_DELETE"].map(s=><option key={s} value={s}>{labels[s]}</option>)}</select></div>
 <div className="desktop-table-wrap"><table className="desktop-table"><thead><tr><th>Cập nhật</th><th>Thư mục</th><th>File</th><th>Trạng thái</th></tr></thead><tbody>{rows.map((f,i)=><tr key={i}><td>{new Date(f.updatedAt).toLocaleString("vi-VN")}</td><td>{f.root}</td><td>{f.relativePath}</td><td>{chip(f.status)}</td></tr>)}</tbody></table>{!rows.length&&<div className="desktop-empty">{running?"Không có file phù hợp.":"Bắt đầu phiên đồng bộ để xem trạng thái file."}</div>}</div></section>;
 return <main className="app-shell"><aside className="sidebar"><div className="brand-mark"><span>R</span> Relay</div><div className="desktop-tag">DESKTOP AGENT</div><nav>{nav.map(([key,icon,title])=><button key={key} className={"nav-item "+(view===key?"active":"")} aria-current={view===key?"page":undefined} onClick={()=>setView(key)}><span className="nav-icon">{icon}</span>{title}</button>)}</nav><div className="sidebar-footer"><div className="connection"><i style={undefined}/>{connected?"Agent cục bộ sẵn sàng":"Mất kết nối agent"}</div><button className="logout-button" onClick={exit} disabled={busy}>Thoát ứng dụng <span>→</span></button></div></aside>
 <section className="workspace"><header className="topbar"><div><p className="eyebrow">RELAY · ĐỒNG BỘ TỰ ĐỘNG</p><h1>{nav.find(x=>x[0]===view)?.[2]}</h1></div><div className="topbar-actions">{chip(status.state)}{running?<button className="primary-button" disabled={busy} onClick={stop}>Dừng đồng bộ</button>:<button className="primary-button desktop-primary" disabled={locked||!connected} onClick={start}>{transitional?labels[status.state]:"Bắt đầu đồng bộ"}</button>}</div></header>
 {(error||status.error)&&<p className="error-message" role="alert">{error||status.error}</p>}
 {(view==="overview"||view==="activity")&&status.activeUpload&&<CurrentUpload upload={status.activeUpload}/>}
 {view==="overview"&&<><div className="stats-row"><div className="stat"><span>Đã đồng bộ</span><strong>{count("SYNCED")}/{total}</strong></div><div className="stat"><span>Đang chờ / lỗi</span><strong>{count("PENDING")} / {count("FAILED")}</strong></div><div className="stat"><span>Hàng đợi sự kiện</span><strong>{status.queue}</strong></div></div>
 <section className="upload-card desktop-card"><div className="desktop-statusbar"><div><p className="eyebrow">TIẾN ĐỘ MANIFEST</p><h2>Đồng bộ file</h2></div><strong>{pct}%</strong></div><div className="desktop-progress" role="progressbar" aria-valuenow={pct} aria-valuemin={0} aria-valuemax={100}><div style={{width:pct+"%"}}/></div>
 <div className="desktop-notice">{running?(status.worker&&status.watcher?"Worker và watcher đang hoạt động (không phải xác nhận máy chủ online).":"Worker hoặc watcher chưa sẵn sàng."):"Chưa có phiên đồng bộ. Cấu hình kết nối và chọn thư mục để bắt đầu."}</div>
 <div className="desktop-counts"><div><strong>{count("UNKNOWN")}</strong>Chưa xác định</div><div><strong>{count("UNSUPPORTED")}</strong>Không hỗ trợ</div><div><strong>{count("PENDING_DELETE")}</strong>Chờ xử lý xóa</div></div></section><div className="desktop-grid">{config}{folderPanel}{activity}</div></>}
 {view==="folders"&&folderPanel}{view==="settings"&&config}{view==="activity"&&activity}
 <p className="desktop-footer">Relay Desktop · Tiến độ tổng theo số file; tiến độ multipart theo byte đã xác nhận. Chỉ tải lên; chưa có đồng bộ hai chiều.</p></section></main>
}
createRoot(document.getElementById("root")!).render(<App/>);