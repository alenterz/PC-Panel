package com.pcpanel.app;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.os.Environment;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.TextView;

import org.json.JSONObject;

import java.io.DataInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.net.ServerSocket;
import java.net.Socket;

/**
 * ADB port yönlendirmesi (adb forward tcp:7890 tcp:7890) üzerinden PC'den gelen
 * JPEG karelerini tam ekran gösteren 2. ekran aktivitesi.
 * Uzun basma veya geri tuşu ile PC Panel'e döner.
 */
public class ScreenActivity extends Activity {

    private static final int PORT = 7890;

    private ImageView ivRemoteScreen;
    private TextView tvScreenStatus;

    private volatile boolean running = false;
    private ServerSocket serverSocket;
    private Thread serverThread;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().addFlags(
                WindowManager.LayoutParams.FLAG_FULLSCREEN
                        | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        );

        setContentView(R.layout.activity_screen);
        View decorView = getWindow().getDecorView();
        if (decorView != null) {
            decorView.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LOW_PROFILE);
        }

        ivRemoteScreen = (ImageView) findViewById(R.id.ivRemoteScreen);
        tvScreenStatus = (TextView) findViewById(R.id.tvScreenStatus);

        View root = findViewById(R.id.screenRoot);
        root.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                finish();
                return true;
            }
        });
    }

    @Override
    protected void onStart() {
        super.onStart();
        running = true;
        serverThread = new Thread(new Runnable() {
            @Override
            public void run() {
                listenLoop();
            }
        });
        serverThread.start();
    }

    @Override
    protected void onStop() {
        super.onStop();
        running = false;
        closeServer();
        sendStopCommand();
    }

    private void sendStopCommand() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    File ext = Environment.getExternalStorageDirectory();
                    File tmp = new File(ext, "pcpanel/cmd.json.tmp");
                    File target = new File(ext, "pcpanel/cmd.json");
                    JSONObject obj = new JSONObject();
                    obj.put("id", System.currentTimeMillis());
                    obj.put("screen_stream", false);
                    OutputStreamWriter w = new OutputStreamWriter(new FileOutputStream(tmp), "UTF-8");
                    w.write(obj.toString());
                    w.flush();
                    w.close();
                    if (target.exists()) {
                        target.delete();
                    }
                    tmp.renameTo(target);
                } catch (Exception ignored) {
                }
            }
        }).start();
    }

    private void listenLoop() {
        try {
            serverSocket = new ServerSocket(PORT);
            while (running) {
                Socket client = null;
                try {
                    client = serverSocket.accept();
                    client.setTcpNoDelay(true);
                    DataInputStream dis = new DataInputStream(client.getInputStream());

                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            tvScreenStatus.setVisibility(View.GONE);
                        }
                    });

                    while (running) {
                        int len = dis.readInt();
                        if (len <= 0 || len > 5 * 1024 * 1024) {
                            break;
                        }
                        byte[] buf = new byte[len];
                        dis.readFully(buf, 0, len);
                        final Bitmap bmp = BitmapFactory.decodeByteArray(buf, 0, len);
                        if (bmp != null) {
                            runOnUiThread(new Runnable() {
                                @Override
                                public void run() {
                                    ivRemoteScreen.setImageBitmap(bmp);
                                }
                            });
                        }
                    }
                } catch (Exception ignored) {
                } finally {
                    if (client != null) {
                        try {
                            client.close();
                        } catch (Exception ignored) {
                        }
                    }
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (running) {
                                tvScreenStatus.setVisibility(View.VISIBLE);
                            }
                        }
                    });
                }
            }
        } catch (Exception ignored) {
        }
    }

    private void closeServer() {
        if (serverSocket != null) {
            try {
                serverSocket.close();
            } catch (Exception ignored) {
            }
            serverSocket = null;
        }
    }
}
