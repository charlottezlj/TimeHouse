package com.restartday.fitness.app;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageDecoder;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.UUID;

/** Camera grants apply only to a random, temporary capture. Saved meals are never served. */
public final class MealPhotoProvider extends ContentProvider {
    private static final java.util.concurrent.Executor IO = java.util.concurrent.Executors.newSingleThreadExecutor();
    private static final String AUTHORITY = "com.restartday.fitness.mealcamera";

    static String newId() { return UUID.randomUUID().toString() + ".jpg"; }
    static boolean valid(String id) { return id != null && id.matches("[a-f0-9-]{36}\\.jpg"); }

    static Uri captureUri(String id) {
        return new Uri.Builder().scheme("content").authority(AUTHORITY).appendPath(id).build();
    }

    static File capture(Context context, String id) {
        if (!valid(id)) throw new SecurityException("Invalid capture");
        return new File(context.getCacheDir(), "camera-" + id);
    }

    static File photo(Context context, String id) {
        if (!valid(id)) throw new SecurityException("Invalid photo");
        return new File(new File(context.getNoBackupFilesDir(), "meals"), id);
    }

    static void thumbnail(android.widget.ImageView view, File photo) {
        IO.execute(() -> {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = 8;
            options.inPreferredConfig = Bitmap.Config.RGB_565;
            Bitmap thumb = BitmapFactory.decodeFile(photo.getPath(), options);
            view.post(() -> view.setImageBitmap(thumb));
        });
    }

    // Discard interrupted drafts and photos evicted by the daily history cap after a grace period.
    static void prune(Context context, java.util.Set<String> keep) {
        long before = System.currentTimeMillis() - 86_400_000L;
        IO.execute(() -> {
            File[] saved = new File(context.getNoBackupFilesDir(), "meals").listFiles();
            if (saved != null) for (File file : saved) {
                if (valid(file.getName()) && !keep.contains(file.getName()) && file.lastModified() < before) file.delete();
            }
            File[] cache = context.getCacheDir().listFiles();
            if (cache != null) for (File file : cache) {
                String name = file.getName();
                if (name.startsWith("camera-") && valid(name.substring(7)) && !keep.contains(name.substring(7))
                        && file.lastModified() < before) file.delete();
            }
        });
    }

    // ImageDecoder handles orientation and samples before decoding. Re-encode without EXIF.
    static String save(Context context, Uri uri, File camera) throws IOException {
        ImageDecoder.Source source;
        if (camera != null) source = ImageDecoder.createSource(camera);
        else {
            if (uri == null || !"content".equals(uri.getScheme()) || AUTHORITY.equals(uri.getAuthority())) {
                throw new IOException("Invalid source");
            }
            source = ImageDecoder.createSource(context.getContentResolver(), uri);
        }
        Bitmap image = ImageDecoder.decodeBitmap(source, (decoder, info, ignored) -> {
            int width = info.getSize().getWidth(), height = info.getSize().getHeight();
            double ratio = Math.min(1, 1280.0 / Math.max(width, height));
            decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            decoder.setTargetSize(Math.max(1, (int) (width * ratio)), Math.max(1, (int) (height * ratio)));
        });
        String id = newId();
        File dest = photo(context, id);
        try {
            dest.getParentFile().mkdirs();
            try (FileOutputStream stream = new FileOutputStream(dest)) {
                if (!image.compress(Bitmap.CompressFormat.JPEG, 86, stream)) throw new IOException("Unable to save");
            }
            return id;
        } catch (IOException error) {
            dest.delete();
            throw error;
        } finally {
            image.recycle();
        }
    }

    private File file(Uri uri) throws FileNotFoundException {
        String id = uri.getLastPathSegment();
        if (!valid(id) || !captureUri(id).equals(uri)) throw new FileNotFoundException();
        File result = capture(getContext(), id);
        if (!result.isFile()) throw new FileNotFoundException();
        return result;
    }

    @Override public boolean onCreate() { return true; }
    @Override public String getType(Uri uri) { return "image/jpeg"; }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        return ParcelFileDescriptor.open(file(uri), ParcelFileDescriptor.parseMode(mode) & ~ParcelFileDescriptor.MODE_CREATE);
    }

    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] args, String order) {
        String[] columns = projection != null ? projection
                : new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        MatrixCursor result = new MatrixCursor(columns);
        try {
            File file = file(uri);
            MatrixCursor.RowBuilder row = result.newRow();
            for (String column : columns) {
                if (OpenableColumns.DISPLAY_NAME.equals(column)) row.add(file.getName());
                else if (OpenableColumns.SIZE.equals(column)) row.add(file.length());
                else row.add(null);
            }
        } catch (FileNotFoundException ignored) { }
        return result;
    }
    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String s, String[] args) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String s, String[] args) { throw new UnsupportedOperationException(); }
}
