package com.kudari.lite;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * Hands an exported GPX file to the app the user shares it with (read only, one file at a time).
 * Only plain file names inside the app's export folder are served.
 */
public class ExportProvider extends ContentProvider {
  static final String AUTHORITY = "com.kudari.lite.export";

  static Uri uriFor(File f) {
    return Uri.parse("content://" + AUTHORITY + "/" + f.getName());
  }

  private File fileFor(Uri uri) throws FileNotFoundException {
    String name = uri.getLastPathSegment();
    if (name == null || !name.matches("[A-Za-z0-9._-]+") || name.startsWith(".")) throw new FileNotFoundException();
    File f = new File(new File(getContext().getFilesDir(), "export"), name);
    if (!f.isFile()) throw new FileNotFoundException();
    return f;
  }

  @Override public boolean onCreate() {
    return true;
  }

  @Override public String getType(Uri uri) {
    return "application/gpx+xml";
  }

  @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
    return ParcelFileDescriptor.open(fileFor(uri), ParcelFileDescriptor.MODE_READ_ONLY);
  }

  @Override public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) {
    File f;
    try {
      f = fileFor(uri);
    } catch (FileNotFoundException e) {
      return null;
    }
    MatrixCursor c = new MatrixCursor(new String[] {OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
    c.addRow(new Object[] {f.getName(), f.length()});
    return c;
  }

  @Override public Uri insert(Uri uri, ContentValues values) {
    return null;
  }

  @Override public int delete(Uri uri, String selection, String[] args) {
    return 0;
  }

  @Override public int update(Uri uri, ContentValues values, String selection, String[] args) {
    return 0;
  }
}
