package br.com.pedroflix.home;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.util.AtomicFile;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/** Called only on the IO executor. URI access comes exclusively from the system document picker. */
final class LocalDocuments {
    private final Context context;
    LocalDocuments(Context context) { this.context = context.getApplicationContext(); }
    private AtomicFile wallpaper() { return new AtomicFile(new File(context.getFilesDir(), "wallpaper.jpg")); }
    Bitmap loadWallpaper() throws IOException {
        if (!wallpaper().getBaseFile().exists()) return null;
        try (InputStream stream = wallpaper().openRead()) { return BitmapFactory.decodeStream(stream); }
    }
    Bitmap importWallpaper(Uri uri) throws IOException {
        requireContent(uri);
        byte[] bytes = read(uri, 24 * 1024 * 1024);
        BitmapFactory.Options bounds = new BitmapFactory.Options(); bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw new IOException("Imagem inválida");
        BitmapFactory.Options options = new BitmapFactory.Options(); options.inPreferredConfig = Bitmap.Config.RGB_565;
        options.inSampleSize = 1;
        while (bounds.outWidth / options.inSampleSize > 1920 || bounds.outHeight / options.inSampleSize > 1080) options.inSampleSize *= 2;
        Bitmap bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
        if (bitmap == null) throw new IOException("Imagem não suportada");
        AtomicFile file = wallpaper(); FileOutputStream output = null;
        try {
            output = file.startWrite();
            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 90, output)) throw new IOException("Falha ao salvar imagem");
            file.finishWrite(output);
        } catch (IOException exception) { file.failWrite(output); throw exception; }
        return bitmap;
    }
    String readBackup(Uri uri) throws IOException { return new String(read(uri, 65536), StandardCharsets.UTF_8); }
    void writeBackup(Uri uri, String json) throws IOException {
        requireContent(uri);
        try (OutputStream output = context.getContentResolver().openOutputStream(uri, "wt")) {
            if (output == null) throw new IOException("Documento indisponível");
            output.write(json.getBytes(StandardCharsets.UTF_8));
        }
    }
    private byte[] read(Uri uri, int maximum) throws IOException {
        requireContent(uri);
        try (InputStream input = context.getContentResolver().openInputStream(uri);
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            if (input == null) throw new IOException("Arquivo indisponível");
            byte[] buffer = new byte[8192]; int size;
            while ((size = input.read(buffer)) != -1) {
                if (Thread.currentThread().isInterrupted()) throw new IOException("Operação cancelada");
                if (output.size() + size > maximum) throw new IOException("Arquivo excede o limite permitido");
                output.write(buffer, 0, size);
            }
            return output.toByteArray();
        }
    }
    private void requireContent(Uri uri) throws IOException {
        if (uri == null || !"content".equals(uri.getScheme())) throw new IOException("Selecione um documento pelo sistema");
    }
}
