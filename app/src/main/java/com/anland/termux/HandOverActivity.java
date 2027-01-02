package com.anland.termux;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.webkit.MimeTypeMap;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import java.io.File;
import java.util.ArrayList;
import java.util.Locale;

/**
 * Hands files of the desktop to Android's apps: opens one, for example a document in Google Docs, or shares any number
 * of them. Shows nothing itself. Not exported: whoever starts it runs with the user id of this app.
 */
public final class HandOverActivity extends Activity {
    private static final String ANY_TYPE = "*/*";

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        String[] paths = getIntent().getStringArrayExtra("files");
        if (paths != null && paths.length > 0) {
            try {
                startActivity(getIntent().getBooleanExtra("share", false) ? share(paths) : open(paths[0]));
            } catch (ActivityNotFoundException | IllegalArgumentException e) {
                Toast.makeText(this, R.string.hand_over_failed, Toast.LENGTH_LONG).show();
            }
        }
        finish();
    }

    private Intent open(String path) {
        return new Intent(Intent.ACTION_VIEW)
                .setDataAndType(uriOf(path), typeOf(path))
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
    }

    private Intent share(String[] paths) {
        ArrayList<Uri> uris = new ArrayList<>();
        String type = typeOf(paths[0]);
        for (String path : paths) {
            uris.add(uriOf(path));
            if (!typeOf(path).equals(type)) type = ANY_TYPE;
        }
        Intent intent = uris.size() == 1
                ? new Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.get(0))
                : new Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
        return Intent.createChooser(intent.setType(type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null);
    }

    /** The am command separates paths with a comma and leaves the backslash before one that belongs to a name. */
    private Uri uriOf(String path) {
        return FileProvider.getUriForFile(this, getPackageName() + ".files", new File(path.replace("\\,", ",")));
    }

    private static String typeOf(String path) {
        String extension = path.substring(path.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        String type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension);
        return type == null ? ANY_TYPE : type;
    }
}
