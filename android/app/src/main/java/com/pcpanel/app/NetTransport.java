package com.pcpanel.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Environment;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;

/**
 * Yerel Wi-Fi üzerinden PC'yi UDP ile otomatik keşfeden ve HTTP üzerinden
 * data.json / kapak / ikon / komut alışverişi yapan yardımcı sınıf.
 */
public final class NetTransport {

    private static final int UDP_PORT = 18766;
    private static final String PREFS_NAME = "pc_panel_net_prefs";
    private static final String KEY_BASE_URL = "pc_base_url";

    private static volatile String cachedBaseUrl = null;
    private static volatile long lastDiscoverAttemptMs = 0L;
    private static volatile String lastDownloadedThumbId = "";
    private static final java.util.Set<String> missingIcons = java.util.Collections.synchronizedSet(new java.util.HashSet<String>());

    private NetTransport() {
    }

    public static String getBaseUrl(Context ctx) {
        if (cachedBaseUrl != null && cachedBaseUrl.length() > 0) {
            return cachedBaseUrl;
        }
        if (ctx != null) {
            SharedPreferences sp = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            String saved = sp.getString(KEY_BASE_URL, "");
            if (saved != null && saved.length() > 0) {
                cachedBaseUrl = saved;
                return saved;
            }
        }
        return "";
    }

    private static void setBaseUrl(Context ctx, String url) {
        cachedBaseUrl = url;
        if (ctx != null) {
            ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_BASE_URL, url != null ? url : "")
                    .apply();
        }
    }

    public static String discoverPcSync(Context ctx) {
        long now = System.currentTimeMillis();
        if (now - lastDiscoverAttemptMs < 3000L) {
            return "";
        }
        lastDiscoverAttemptMs = now;

        DatagramSocket sock = null;
        try {
            sock = new DatagramSocket(UDP_PORT);
            sock.setBroadcast(true);
            sock.setSoTimeout(1500);

            byte[] req = "PCPANEL_DISCOVER".getBytes("ASCII");
            DatagramPacket outPkt = new DatagramPacket(
                    req, req.length, InetAddress.getByName("255.255.255.255"), UDP_PORT);
            sock.send(outPkt);

            byte[] buf = new byte[256];
            long deadline = System.currentTimeMillis() + 1800L;
            while (System.currentTimeMillis() < deadline) {
                DatagramPacket inPkt = new DatagramPacket(buf, buf.length);
                sock.receive(inPkt);
                String msg = new String(inPkt.getData(), 0, inPkt.getLength(), "ASCII").trim();
                if (msg.startsWith("PCPANEL_SERVER:")) {
                    String portStr = msg.substring("PCPANEL_SERVER:".length()).trim();
                    int port = Integer.parseInt(portStr);
                    String ip = inPkt.getAddress().getHostAddress();
                    String baseUrl = "http://" + ip + ":" + port;
                    setBaseUrl(ctx, baseUrl);
                    return baseUrl;
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (sock != null) {
                try {
                    sock.close();
                } catch (Exception ignored) {
                }
            }
        }
        return "";
    }

    public static boolean fetchDataAndSyncFiles(Context ctx, File dataFile, File dataTmpFile) {
        String baseUrl = getBaseUrl(ctx);
        byte[] jsonBytes = null;
        if (baseUrl.length() > 0) {
            jsonBytes = httpGetBytes(baseUrl + "/data.json", 1200);
        }
        if (jsonBytes == null) {
            String discovered = discoverPcSync(ctx);
            if (discovered.length() > 0) {
                baseUrl = discovered;
                jsonBytes = httpGetBytes(baseUrl + "/data.json", 1200);
            }
        }
        if (jsonBytes == null || jsonBytes.length == 0) {
            return false;
        }

        try {
            String jsonStr = new String(jsonBytes, "UTF-8");
            JSONObject obj = new JSONObject(jsonStr);

            File parent = dataFile.getParentFile();
            if (parent != null && !parent.exists()) {
                parent.mkdirs();
            }

            // Önce data.json'u hemen yaz ki ikon/kapak indirmeleri veri akışını geciktirmesin
            boolean dataOk = writeBytesAtomic(jsonBytes, dataTmpFile, dataFile);

            // Medya kapağı değiştiyse indir
            String thumbId = obj.optString("media_thumb_id", "");
            if (thumbId.length() > 0 && !thumbId.equals(lastDownloadedThumbId)) {
                byte[] thumbBytes = httpGetBytes(baseUrl + "/media_thumb.jpg", 2000);
                if (thumbBytes != null && thumbBytes.length > 0) {
                    File thumbFile = new File(parent, "media_thumb.jpg");
                    File thumbTmp = new File(parent, "media_thumb.jpg.tmp");
                    if (writeBytesAtomic(thumbBytes, thumbTmp, thumbFile)) {
                        lastDownloadedThumbId = thumbId;
                    }
                }
            }

            // Eksik uygulama ikonlarını indir (404 dönenleri tekrar deneme)
            JSONArray apps = obj.optJSONArray("apps");
            if (apps != null && parent != null) {
                File iconsDir = new File(parent, "icons");
                if (!iconsDir.exists()) {
                    iconsDir.mkdirs();
                }
                for (int i = 0; i < apps.length(); i++) {
                    JSONObject item = apps.optJSONObject(i);
                    if (item == null) {
                        continue;
                    }
                    String id = item.optString("id", "");
                    if (id.length() == 0 || missingIcons.contains(id)) {
                        continue;
                    }
                    File iconFile = new File(iconsDir, id + ".png");
                    if (!iconFile.exists()) {
                        byte[] iconBytes = httpGetBytes(baseUrl + "/icons/" + id + ".png", 1000);
                        if (iconBytes != null && iconBytes.length > 0) {
                            File iconTmp = new File(iconsDir, id + ".png.tmp");
                            writeBytesAtomic(iconBytes, iconTmp, iconFile);
                        } else {
                            missingIcons.add(id);
                        }
                    }
                }
            }

            return dataOk;
        } catch (Exception e) {
            return false;
        }
    }

    public static boolean sendCommandHttp(Context ctx, JSONObject cmd) {
        String baseUrl = getBaseUrl(ctx);
        if (baseUrl.length() == 0) {
            baseUrl = discoverPcSync(ctx);
        }
        if (baseUrl.length() == 0) {
            return false;
        }
        HttpURLConnection conn = null;
        try {
            byte[] body = cmd.toString().getBytes("UTF-8");
            URL url = new URL(baseUrl + "/cmd");
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(1000);
            conn.setReadTimeout(1000);
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            conn.setFixedLengthStreamingMode(body.length);
            OutputStream os = conn.getOutputStream();
            os.write(body);
            os.flush();
            os.close();
            int code = conn.getResponseCode();
            return code >= 200 && code < 300;
        } catch (Exception e) {
            return false;
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private static byte[] httpGetBytes(String urlStr, int timeoutMs) {
        HttpURLConnection conn = null;
        InputStream is = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(timeoutMs);
            conn.setReadTimeout(timeoutMs);
            conn.setRequestMethod("GET");
            if (conn.getResponseCode() != 200) {
                return null;
            }
            is = conn.getInputStream();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = is.read(buf)) != -1) {
                bos.write(buf, 0, n);
            }
            return bos.toByteArray();
        } catch (Exception e) {
            return null;
        } finally {
            if (is != null) {
                try {
                    is.close();
                } catch (Exception ignored) {
                }
            }
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private static boolean writeBytesAtomic(byte[] bytes, File tmpFile, File targetFile) {
        FileOutputStream fos = null;
        try {
            fos = new FileOutputStream(tmpFile, false);
            fos.write(bytes);
            fos.flush();
            fos.close();
            fos = null;
            // Android/Linux'ta renameTo hedef dosyayı silmeden atomik olarak üzerine yazar
            if (tmpFile.renameTo(targetFile)) {
                return true;
            }
            if (targetFile.exists()) {
                targetFile.delete();
            }
            return tmpFile.renameTo(targetFile);
        } catch (Exception e) {
            return false;
        } finally {
            if (fos != null) {
                try {
                    fos.close();
                } catch (Exception ignored) {
                }
            }
        }
    }
}
