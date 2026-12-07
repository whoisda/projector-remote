package dev.projector.remote;

import android.app.*;
import android.content.*;

import android.graphics.Point;
import android.net.wifi.WifiManager;
import android.os.*;
import android.provider.Settings;
import android.graphics.*;
import android.view.*;
import android.widget.Toast;
import java.io.*;
import java.lang.reflect.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;

public final class RemoteService extends Service {
 public static final int PORT=8088;
 public static volatile String problem="";
 private final Handler handler=new Handler(Looper.getMainLooper());
 private volatile boolean alive=true;
 private ServerSocket listener;
 private PowerManager.WakeLock wake;
 private WifiManager.WifiLock wifi;
 private boolean showSetup;
 private String lastIp="";
 private Object inputManager;
 private Method inject;
 private final Object inputLock=new Object();
 private final Map<String,long[]> failures=new HashMap<>();
 private ThreadPoolExecutor workers;
 private CursorView cursor;
 private WindowManager.LayoutParams cursorLayout;
 private float cursorX=400,cursorY=240;
 private final Runnable hideCursor=()->setCursor(false,cursorX,cursorY);
 static SharedPreferences prefs(Context c){return c.getSharedPreferences("remote",MODE_PRIVATE);}
 public static synchronized String pin(Context c){SharedPreferences p=prefs(c);String s=p.getString("pin",null);if(s==null){s=String.format(Locale.US,"%06d",new SecureRandom().nextInt(1000000));p.edit().putString("pin",s).commit();}return s;}
 public static void start(Context c,boolean show){Intent i=new Intent(c,RemoteService.class).putExtra("showSetup",show);if(Build.VERSION.SDK_INT>=26)c.startForegroundService(i);else c.startService(i);}
 @Override public IBinder onBind(Intent i){return null;}
 @Override public void onCreate(){super.onCreate();pin(this);notification();
  try{wake=((PowerManager)getSystemService(POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"ProjectorRemote:server");wake.acquire();WifiManager w=(WifiManager)getApplicationContext().getSystemService(WIFI_SERVICE);wifi=w.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF,"ProjectorRemote:wifi");wifi.acquire();}catch(Exception e){problem="Network lock: "+e.getMessage();}
  try{Class<?> k=Class.forName("android.hardware.input.InputManager");inputManager=k.getMethod("getInstance").invoke(null);inject=k.getMethod("injectInputEvent",InputEvent.class,int.class);}catch(Exception e){problem="Input permission unavailable: "+e.getMessage();}
  workers=new ThreadPoolExecutor(2,4,30,TimeUnit.SECONDS,new ArrayBlockingQueue<Runnable>(16));
  new Thread(()->serve(),"projector-http").start();handler.post(tick);
 }
 @Override public int onStartCommand(Intent i,int flags,int id){if(i!=null&&i.getBooleanExtra("showSetup",false))showSetup=true;return START_STICKY;}
 private final Runnable tick=new Runnable(){public void run(){if(!alive)return;String ip=currentIp();if(!ip.equals(lastIp)){lastIp=ip;notification();if(!ip.isEmpty())Toast.makeText(RemoteService.this,"Projector remote: http://"+ip+":"+PORT,Toast.LENGTH_LONG).show();}if(showSetup&&!ip.isEmpty()){showSetup=false;startActivity(new Intent(RemoteService.this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));}handler.postDelayed(this,5000);}};
 public static String currentIp(){try{Enumeration<NetworkInterface> n=NetworkInterface.getNetworkInterfaces();while(n.hasMoreElements()){NetworkInterface net=n.nextElement();if(!net.isUp()||net.isLoopback())continue;Enumeration<InetAddress> a=net.getInetAddresses();while(a.hasMoreElements()){InetAddress ip=a.nextElement();if(ip instanceof Inet4Address&&!ip.isLoopbackAddress()&&!ip.isLinkLocalAddress())return ip.getHostAddress();}}}catch(Exception ignored){}return "";}
 private void notification(){String channel="remote";NotificationManager nm=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);if(Build.VERSION.SDK_INT>=26)nm.createNotificationChannel(new NotificationChannel(channel,"Projector remote",NotificationManager.IMPORTANCE_LOW));Intent i=new Intent(this,MainActivity.class);PendingIntent pi=PendingIntent.getActivity(this,0,i,PendingIntent.FLAG_UPDATE_CURRENT|(Build.VERSION.SDK_INT>=23?PendingIntent.FLAG_IMMUTABLE:0));Notification.Builder b=Build.VERSION.SDK_INT>=26?new Notification.Builder(this,channel):new Notification.Builder(this);String ip=currentIp();startForeground(1,b.setSmallIcon(android.R.drawable.ic_menu_compass).setContentTitle("Projector Remote is running").setContentText(ip.isEmpty()?"Waiting for Wi-Fi":"http://"+ip+":"+PORT).setContentIntent(pi).setOngoing(true).build());}
 private void serve(){while(alive){try{listener=new ServerSocket();listener.setReuseAddress(true);listener.bind(new InetSocketAddress(PORT));while(alive){final Socket s=listener.accept();try{workers.execute(()->handle(s));}catch(RejectedExecutionException e){s.close();}}}catch(IOException e){if(alive){problem="Server: "+e.getMessage();try{Thread.sleep(1500);}catch(InterruptedException ignored){}}}finally{if(listener!=null)try{listener.close();}catch(Exception ignored){}}}}
 private static String line(InputStream in,int limit)throws IOException{ByteArrayOutputStream b=new ByteArrayOutputStream();int c;while((c=in.read())!=-1){if(c==10)break;if(c!=13)b.write(c);if(b.size()>limit)throw new IOException("Header too large");}return b.toString("UTF-8");}
 private void handle(Socket s){try(Socket socket=s){socket.setSoTimeout(4000);InputStream in=new BufferedInputStream(socket.getInputStream());String[] first=line(in,2048).split(" ");if(first.length!=3)return;String method=first[0],path=first[1].split("\\?",2)[0];Map<String,String> h=new HashMap<>();int total=0;while(true){String l=line(in,4096);if(l.isEmpty())break;total+=l.length();if(total>16384)return;int colon=l.indexOf(':');if(colon>0)h.put(l.substring(0,colon).trim().toLowerCase(Locale.US),l.substring(colon+1).trim());}int len=Integer.parseInt(h.getOrDefault("content-length","0"));if(len<0||len>1024){respond(socket,413,"application/json","{\"error\":\"Request too large\"}",null);return;}byte[] raw=new byte[len];for(int off=0;off<len;){int n=in.read(raw,off,len-off);if(n<0)throw new EOFException();off+=n;}String body=new String(raw,StandardCharsets.UTF_8);OutputStream out=socket.getOutputStream();
   if(path.equals("/api/login")&&method.equals("POST")){login(socket,body,socket.getInetAddress().getHostAddress());return;}
   boolean auth=authorized(h.getOrDefault("cookie",""));
   if(path.equals("/")&&method.equals("GET")){asset(socket,auth?"index.html":"login.html");return;}
   if(!auth){respond(socket,401,"application/json","{\"error\":\"Pair this phone again\"}",null);return;}
   if(path.equals("/api/text")&&method.equals("POST")){if(body.isEmpty()||body.length()>256){respond(socket,400,"application/json","{\"error\":\"Use 1–256 characters\"}",null);return;}try{synchronized(inputLock){((ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("Phone keyboard",body));key(KeyEvent.KEYCODE_PASTE);}respond(socket,200,"application/json","{\"ok\":true}",null);}catch(Exception e){respond(socket,500,"application/json","{\"error\":\"Select a text field on the projector first\"}",null);}return;}
   if(path.equals("/api/control")&&method.equals("POST")){if(body.equals("status")){respond(socket,200,"application/json","{\"ok\":true,\"ip\":\""+currentIp()+"\",\"version\":\"0.2.0\"}",null);return;}try{synchronized(inputLock){command(body);}respond(socket,200,"application/json","{\"ok\":true}",null);}catch(Exception e){android.util.Log.e("ProjectorRemote","Command failed",e);respond(socket,500,"application/json","{\"ok\":false,\"error\":\"Control unavailable; check projector setup\"}",null);}return;}
   respond(socket,404,"application/json","{\"error\":\"Not found\"}",null);
  }catch(Exception ignored){}}
 private synchronized void login(Socket s,String body,String address)throws Exception{long now=System.currentTimeMillis();long[] f=failures.get(address);if(f!=null&&f[1]>now){respond(s,429,"application/json","{\"error\":\"Too many attempts. Wait 30 seconds.\"}",null);return;}if(!MessageDigest.isEqual(body.getBytes(StandardCharsets.UTF_8),pin(this).getBytes(StandardCharsets.UTF_8))){if(f==null)f=new long[]{0,0};f[0]++;if(f[0]>=5){f[0]=0;f[1]=now+30000;}if(failures.size()>128)failures.clear();failures.put(address,f);respond(s,403,"application/json","{\"error\":\"Incorrect PIN\"}",null);return;}failures.remove(address);byte[] bytes=new byte[24];new SecureRandom().nextBytes(bytes);String token=hex(bytes),key="session_"+hash(token);SharedPreferences p=prefs(this);SharedPreferences.Editor e=p.edit();int n=0;for(String k:p.getAll().keySet())if(k.startsWith("session_")){if(p.getLong(k,0)<now)e.remove(k);else n++;}if(n>=16){respond(s,429,"application/json","{\"error\":\"Phone limit reached. Save the PIN again to forget old phones.\"}",null);return;}e.putLong(key,now+2592000000L).commit();respond(s,200,"application/json","{\"ok\":true}","Set-Cookie: projector_session="+token+"; HttpOnly; SameSite=Strict; Path=/; Max-Age=2592000\r\n");}
 private boolean authorized(String cookie){for(String c:cookie.split(";")){String[] p=c.trim().split("=",2);if(p.length==2&&p[0].equals("projector_session")&&p[1].matches("[0-9a-f]{48}"))return prefs(this).getLong("session_"+hash(p[1]),0)>System.currentTimeMillis();}return false;}
 private static String hash(String s){try{return hex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException(e);}}
 private static String hex(byte[] b){StringBuilder s=new StringBuilder();for(byte x:b)s.append(String.format(Locale.US,"%02x",x&255));return s.toString();}
 private void asset(Socket s,String name)throws IOException{ByteArrayOutputStream out=new ByteArrayOutputStream();try(InputStream in=getAssets().open(name)){byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1)out.write(b,0,n);}respondBytes(s,200,"text/html; charset=utf-8",out.toByteArray(),null);}
 private void respond(Socket s,int status,String type,String body,String extra)throws IOException{respondBytes(s,status,type,body.getBytes(StandardCharsets.UTF_8),extra);}
 private void respondBytes(Socket s,int status,String type,byte[] body,String extra)throws IOException{String header="HTTP/1.1 "+status+" "+(status==200?"OK":"Error")+"\r\nContent-Type: "+type+"\r\nContent-Length: "+body.length+"\r\nConnection: close\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\nX-Frame-Options: DENY\r\nReferrer-Policy: no-referrer\r\n"+(extra==null?"":extra)+"\r\n";OutputStream out=s.getOutputStream();out.write(header.getBytes(StandardCharsets.US_ASCII));out.write(body);out.flush();}
 private void inject(InputEvent event)throws Exception{if(inject==null)throw new SecurityException("Input unavailable");Object result=inject.invoke(inputManager,event,2);if(Boolean.FALSE.equals(result))throw new SecurityException("Input rejected");}
 private void key(int code)throws Exception{long t=SystemClock.uptimeMillis();inject(new KeyEvent(t,t,KeyEvent.ACTION_DOWN,code,0,0,KeyCharacterMap.VIRTUAL_KEYBOARD,0,0,InputDevice.SOURCE_DPAD));inject(new KeyEvent(t,SystemClock.uptimeMillis(),KeyEvent.ACTION_UP,code,0,0,KeyCharacterMap.VIRTUAL_KEYBOARD,0,0,InputDevice.SOURCE_DPAD));}
 private void touch(int action,long down,float x,float y)throws Exception{MotionEvent e=MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,x,y,0);e.setSource(InputDevice.SOURCE_TOUCHSCREEN);try{inject(e);}finally{e.recycle();}}
 private int number(String s,int max){int n=Integer.parseInt(s);if(n<0||n>max)throw new IllegalArgumentException();return n;}
 private void command(String c)throws Exception{int code=-1;switch(c){case "up":code=19;break;case "down":code=20;break;case "left":code=21;break;case "right":code=22;break;case "ok":code=23;break;case "home":code=3;break;case "back":code=4;break;case "menu":code=82;break;case "volup":code=24;break;case "voldown":code=25;break;case "mute":code=164;break;case "enter":code=66;break;case "delete":code=67;break;case "tab":code=61;break;case "mouse_on":setCursor(true,cursorX,cursorY);return;case "mouse_off":setCursor(false,cursorX,cursorY);return;case "scrollup":scroll(3);return;case "scrolldown":scroll(-3);return;case "settings":launch("com.twd.setting","com.twd.setting.MainActivity");return;case "source":launch("com.twd.twdcamera","com.twd.twdcamera.MainActivity");return;case "power":long t=SystemClock.uptimeMillis();inject(new KeyEvent(t,t,KeyEvent.ACTION_DOWN,26,0));try{Thread.sleep(850);}finally{inject(new KeyEvent(t,SystemClock.uptimeMillis(),KeyEvent.ACTION_UP,26,0));}return;default:break;}
  if(code!=-1){key(code);return;}String[] p=c.split(":");Point size=new Point();((WindowManager)getSystemService(WINDOW_SERVICE)).getDefaultDisplay().getRealSize(size);
  if(p.length==3&&(p[0].equals("move")||p[0].equals("click"))){float x=number(p[1],799)*size.x/800f,y=number(p[2],479)*size.y/480f;setCursor(true,x,y);if(p[0].equals("click")){long t=SystemClock.uptimeMillis();touch(0,t,x,y);touch(1,t,x,y);}return;}
  if(p.length==3&&p[0].equals("tap")){float x=number(p[1],799)*size.x/800f,y=number(p[2],479)*size.y/480f;long t=SystemClock.uptimeMillis();touch(0,t,x,y);touch(1,t,x,y);return;}
  if(p.length==5&&p[0].equals("swipe")){float x=number(p[1],799)*size.x/800f,y=number(p[2],479)*size.y/480f,x2=number(p[3],799)*size.x/800f,y2=number(p[4],479)*size.y/480f;long t=SystemClock.uptimeMillis();touch(0,t,x,y);for(int i=1;i<=12;i++){Thread.sleep(25);touch(2,t,x+(x2-x)*i/12f,y+(y2-y)*i/12f);}touch(1,t,x2,y2);return;}throw new IllegalArgumentException("Unknown command");}
 private void scroll(float amount)throws Exception{MotionEvent.PointerProperties prop=new MotionEvent.PointerProperties();prop.id=0;prop.toolType=MotionEvent.TOOL_TYPE_MOUSE;MotionEvent.PointerCoords coords=new MotionEvent.PointerCoords();coords.x=cursorX;coords.y=cursorY;coords.setAxisValue(MotionEvent.AXIS_VSCROLL,amount);long t=SystemClock.uptimeMillis();MotionEvent event=MotionEvent.obtain(t,t,MotionEvent.ACTION_SCROLL,1,new MotionEvent.PointerProperties[]{prop},new MotionEvent.PointerCoords[]{coords},0,0,1,1,0,0,InputDevice.SOURCE_MOUSE,0);try{inject(event);}finally{event.recycle();}setCursor(true,cursorX,cursorY);}
 private void setCursor(boolean visible,float x,float y){cursorX=x;cursorY=y;handler.post(()->{WindowManager wm=(WindowManager)getSystemService(WINDOW_SERVICE);handler.removeCallbacks(hideCursor);if(!visible){if(cursor!=null){try{wm.removeView(cursor);}catch(Exception ignored){}cursor=null;}return;}if(!Settings.canDrawOverlays(this)){problem="Enable display over other apps for the pointer";return;}try{if(cursor==null){cursor=new CursorView(this);cursorLayout=new WindowManager.LayoutParams(30,38,Build.VERSION.SDK_INT>=26?2038:WindowManager.LayoutParams.TYPE_SYSTEM_OVERLAY,WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE|WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN|WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,PixelFormat.TRANSLUCENT);cursorLayout.gravity=Gravity.TOP|Gravity.LEFT;cursorLayout.x=Math.round(x);cursorLayout.y=Math.round(y);wm.addView(cursor,cursorLayout);}else{cursorLayout.x=Math.round(x);cursorLayout.y=Math.round(y);wm.updateViewLayout(cursor,cursorLayout);}handler.postDelayed(hideCursor,60000);}catch(Exception e){problem="Pointer overlay unavailable";cursor=null;}});}
 private static final class CursorView extends View{private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);CursorView(Context c){super(c);}protected void onDraw(Canvas c){Path arrow=new Path();arrow.moveTo(2,2);arrow.lineTo(2,29);arrow.lineTo(9,22);arrow.lineTo(15,35);arrow.lineTo(21,32);arrow.lineTo(15,20);arrow.lineTo(25,20);arrow.close();paint.setColor(Color.rgb(15,25,12));paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(4);c.drawPath(arrow,paint);paint.setStyle(Paint.Style.FILL);paint.setColor(Color.WHITE);c.drawPath(arrow,paint);}}
 private void launch(String p,String cls){startActivity(new Intent().setComponent(new ComponentName(p,cls)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));}
 @Override public void onDestroy(){alive=false;handler.removeCallbacksAndMessages(null);handler.removeCallbacks(hideCursor);if(cursor!=null)try{((WindowManager)getSystemService(WINDOW_SERVICE)).removeView(cursor);}catch(Exception ignored){}try{if(listener!=null)listener.close();}catch(Exception ignored){}if(workers!=null)workers.shutdownNow();if(wake!=null&&wake.isHeld())wake.release();if(wifi!=null&&wifi.isHeld())wifi.release();super.onDestroy();}
}
