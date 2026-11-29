package com.controllerstar.x360bridge;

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
import java.io.IOException;

/** Read-only, single-file access used only for user-initiated log sharing. */
public final class DiagnosticProvider extends ContentProvider {
    private static final String AUTHORITY_SUFFIX = ".diagnostics";

    public static Uri uriFor(Context context, File report) {
        return new Uri.Builder()
                .scheme("content")
                .authority(context.getPackageName() + AUTHORITY_SUFFIX)
                .appendPath(report.getName())
                .build();
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public String getType(Uri uri) {
        return "text/plain";
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) throw new FileNotFoundException("Diagnostic reports are read-only");
        File report = resolve(uri);
        if (!report.isFile()) throw new FileNotFoundException("Diagnostic report no longer exists");
        try {
            return ParcelFileDescriptor.open(report, ParcelFileDescriptor.MODE_READ_ONLY);
        } catch (IOException e) {
            throw new FileNotFoundException(e.getMessage());
        }
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection,
                        String[] selectionArgs, String sortOrder) {
        File report;
        try {
            report = resolve(uri);
        } catch (FileNotFoundException e) {
            return null;
        }
        String[] columns = projection == null
                ? new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE} : projection;
        MatrixCursor cursor = new MatrixCursor(columns);
        Object[] values = new Object[columns.length];
        for (int i = 0; i < columns.length; ++i) {
            if (OpenableColumns.DISPLAY_NAME.equals(columns[i])) values[i] = report.getName();
            else if (OpenableColumns.SIZE.equals(columns[i])) values[i] = report.length();
            else values[i] = null;
        }
        cursor.addRow(values);
        return cursor;
    }

    private File resolve(Uri uri) throws FileNotFoundException {
        Context context = getContext();
        if (context == null || uri.getPathSegments().size() != 1) {
            throw new FileNotFoundException("Invalid diagnostic URI");
        }
        String name = uri.getLastPathSegment();
        if (name == null || !name.equals(new File(name).getName())
                || !name.startsWith("ControllerStarRail-diagnostic-") || !name.endsWith(".txt")) {
            throw new FileNotFoundException("Invalid diagnostic file");
        }
        File dir = DiagnosticLog.cacheDirectory(context);
        File report = new File(dir, name);
        try {
            if (!report.getCanonicalFile().getParentFile().equals(dir.getCanonicalFile())) {
                throw new FileNotFoundException("Invalid diagnostic path");
            }
        } catch (IOException e) {
            throw new FileNotFoundException("Invalid diagnostic path");
        }
        return report;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException("Read-only provider");
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("Read-only provider");
    }
}
