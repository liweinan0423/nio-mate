package local.niomate.standalone;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.AssetManager;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

/** Loads the Rust daemon library and starts it once per process. */
final class Daemon {
    static final int PORT = 17861;
    static final String BASE_URL = "http://127.0.0.1:" + PORT + "/";

    private static boolean started;

    static {
        System.loadLibrary("nio_mate_android");
    }

    private Daemon() {}

    private static native boolean nativeStart(String filesDir);

    static synchronized boolean start(Context context) {
        if (started) return true;
        try {
            extractWebAssets(context);
        } catch (IOException e) {
            return false;
        }
        started = nativeStart(context.getFilesDir().getAbsolutePath());
        return started;
    }

    /** Web assets ship in the APK; the daemon serves them from files/web. */
    private static void extractWebAssets(Context context) throws IOException {
        SharedPreferences prefs = context.getSharedPreferences("daemon", Context.MODE_PRIVATE);
        String version;
        try {
            version = context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), 0).versionName;
        } catch (Exception e) {
            version = "?";
        }
        File webDir = new File(context.getFilesDir(), "web");
        if (version.equals(prefs.getString("webVersion", null)) && webDir.isDirectory()) {
            return;
        }
        deleteRecursively(webDir);
        copyAssets(context.getAssets(), "web", webDir);
        prefs.edit().putString("webVersion", version).apply();
    }

    private static void copyAssets(AssetManager assets, String from, File to) throws IOException {
        String[] children = assets.list(from);
        if (children == null || children.length == 0) {
            to.getParentFile().mkdirs();
            try (InputStream in = assets.open(from);
                 FileOutputStream out = new FileOutputStream(to)) {
                byte[] buffer = new byte[64 * 1024];
                int read;
                while ((read = in.read(buffer)) > 0) out.write(buffer, 0, read);
            }
            return;
        }
        to.mkdirs();
        for (String child : children) {
            copyAssets(assets, from + "/" + child, new File(to, child));
        }
    }

    private static void deleteRecursively(File file) {
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) for (File child : children) deleteRecursively(child);
        }
        file.delete();
    }
}
