package dev.projector.remote;
import android.app.*;
import android.content.*;
import android.graphics.*;
import android.os.*;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import com.google.zxing.*;
import com.google.zxing.common.BitMatrix;
import java.util.*;
public final class MainActivity extends Activity {
 private final Handler h=new Handler(); private TextView address,status;private ImageView qr;private EditText pin;private String shown="";
 private TextView text(String s,int size){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(Color.rgb(236,242,228));t.setPadding(0,4,0,4);return t;}
 @Override public void onCreate(Bundle b){super.onCreate(b);getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);RemoteService.start(this,false);
 LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.HORIZONTAL);root.setPadding(28,20,28,16);root.setBackgroundColor(Color.rgb(22,28,22));setContentView(root);
 LinearLayout left=new LinearLayout(this);left.setOrientation(1);root.addView(left,new LinearLayout.LayoutParams(0,-1,1));left.addView(text("PROJECTOR REMOTE",26));left.addView(text("Scan on your phone · same Wi-Fi · no ads",14));address=text("Waiting for Wi-Fi…",23);address.setTextIsSelectable(true);left.addView(address);
 left.addView(text("Pairing PIN (4–8 digits)",15));LinearLayout row=new LinearLayout(this);pin=new EditText(this);pin.setId(1001);pin.setContentDescription("Pairing PIN");pin.setText(RemoteService.pin(this));pin.setTextColor(Color.WHITE);pin.setTextSize(24);pin.setInputType(InputType.TYPE_CLASS_NUMBER);row.addView(pin,new LinearLayout.LayoutParams(170,60));Button save=new Button(this);save.setText("Save PIN");save.setId(1002);row.addView(save);left.addView(row);save.setOnClickListener(v->{String s=pin.getText().toString();if(!s.matches("[0-9]{4,8}")){pin.setError("Use 4–8 digits");return;}android.content.SharedPreferences p=RemoteService.prefs(this);android.content.SharedPreferences.Editor e=p.edit().putString("pin",s);for(String k:p.getAll().keySet())if(k.startsWith("session_"))e.remove(k);e.commit();Toast.makeText(this,"PIN saved. Pair your phone once again.",Toast.LENGTH_LONG).show();});
 CheckBox gpu=new CheckBox(this);gpu.setText("Keep keystone stable (GPU composition)");gpu.setTextColor(Color.WHITE);gpu.setChecked(RemoteService.prefs(this).getBoolean("gpu",RemoteService.keystoneDefault()));left.addView(gpu);gpu.setOnCheckedChangeListener((v,on)->{RemoteService.prefs(this).edit().putBoolean("gpu",on).commit();if(on){stopService(new Intent(this,RemoteService.class));RemoteService.start(this,false);}});
 status=text("Starts automatically after reboot.",13);left.addView(status);Button close=new Button(this);close.setText("Done — keep remote running");left.addView(close);close.setOnClickListener(v->finish());
 LinearLayout right=new LinearLayout(this);right.setOrientation(1);right.setPadding(16,16,0,0);qr=new ImageView(this);right.addView(qr,new LinearLayout.LayoutParams(220,220));right.addView(text("Scan to open the remote",14));root.addView(right);h.post(update);
 }
 private final Runnable update=new Runnable(){public void run(){String ip=RemoteService.currentIp(),url=ip.isEmpty()?"Waiting for Wi-Fi…":"http://"+ip+":"+RemoteService.PORT;address.setText(url);boolean allowed=checkSelfPermission("android.permission.INJECT_EVENTS")==android.content.pm.PackageManager.PERMISSION_GRANTED;status.setText(!allowed?"Input permission missing — incompatible firmware signing key.":RemoteService.problem.isEmpty()?"Starts at boot · paired phones remembered":RemoteService.problem);if(!url.equals(shown)&&!ip.isEmpty()){shown=url;try{BitMatrix m=new MultiFormatWriter().encode(url,BarcodeFormat.QR_CODE,220,220);Bitmap b=Bitmap.createBitmap(220,220,Bitmap.Config.RGB_565);for(int y=0;y<220;y++)for(int x=0;x<220;x++)b.setPixel(x,y,m.get(x,y)?Color.BLACK:Color.WHITE);qr.setImageBitmap(b);}catch(Exception ignored){}}h.postDelayed(this,3000);}};
 @Override protected void onDestroy(){h.removeCallbacksAndMessages(null);super.onDestroy();}
}
