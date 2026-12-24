package com.mario.myuienhance.callrec;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;

public final class ShareFileProvider extends ContentProvider {

    public static Uri uriForFile(String fileName) {
        return new Uri.Builder()
                .scheme("content")
                .authority(CallRecConfig.SHARE_AUTHORITY)
                .appendPath(new File(fileName).getName())
                .build();
    }

    @Override public boolean onCreate() { return true; }

    private File resolveFile(Uri uri) {
        Context ctx = getContext();
        if (ctx == null || uri == null) return null;
        String seg = uri.getLastPathSegment();
        if (seg == null || seg.isEmpty()) return null;
        return RecordingStore.getFile(ctx, seg);
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        File f = resolveFile(uri);
        if (f == null || !f.exists()) throw new FileNotFoundException("Not found: " + uri);
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public String getType(Uri uri) {
        String seg = uri != null ? uri.getLastPathSegment() : null;
        if (seg != null && seg.toLowerCase().endsWith(".wav")) return "audio/wav";
        return "audio/mp4";
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        File f = resolveFile(uri);
        if (f == null || !f.exists()) return null;
        String[] cols = (projection != null && projection.length > 0)
                ? projection
                : new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        MatrixCursor mc = new MatrixCursor(cols, 1);
        Object[] row = new Object[cols.length];
        for (int i = 0; i < cols.length; i++) {
            if (OpenableColumns.DISPLAY_NAME.equals(cols[i])) row[i] = f.getName();
            else if (OpenableColumns.SIZE.equals(cols[i])) row[i] = f.length();
        }
        mc.addRow(row);
        return mc;
    }

    @Override public Uri insert(Uri u, ContentValues v) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri u, String s, String[] sa) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri u, ContentValues v, String s, String[] sa) { throw new UnsupportedOperationException(); }
}
