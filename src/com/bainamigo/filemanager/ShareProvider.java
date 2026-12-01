package com.bainamigo.filemanager;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.File;
import java.io.FileNotFoundException;

public class ShareProvider extends ContentProvider {
    static final String AUTH = "com.bainamigo.filemanager.share";

    static Uri uriFor(File f) {
        return new Uri.Builder().scheme("content").authority(AUTH)
            .encodedPath(Uri.encode(f.getAbsolutePath(), "/")).build();
    }

    private File fileOf(Uri u) { return new File(u.getPath()); }

    @Override public boolean onCreate() { return true; }

    @Override public String getType(Uri u) { return Fmt.mime(fileOf(u).getName()); }

    @Override public Cursor query(Uri u, String[] proj, String sel, String[] args, String sort) {
        File f = fileOf(u);
        MatrixCursor c = new MatrixCursor(new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
        c.addRow(new Object[]{f.getName(), f.length()});
        return c;
    }

    @Override public ParcelFileDescriptor openFile(Uri u, String mode) throws FileNotFoundException {
        File f = fileOf(u);
        if (!f.isFile()) throw new FileNotFoundException(u.toString());
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String s, String[] a) { return 0; }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
