package com.futo.music.files

import android.net.Uri
import android.provider.DocumentsContract

fun String.toDisplayPath(fallbackName: String): String {
    return try {
        val uri = Uri.parse(this);
        when (uri.scheme) {
            null -> this;
            "file" -> readableLocalPath(uri.path ?: fallbackName);
            "content" -> {
                val documentId = when {
                    "document" in uri.pathSegments -> DocumentsContract.getDocumentId(uri);
                    DocumentsContract.isTreeUri(uri) -> DocumentsContract.getTreeDocumentId(uri);
                    else -> return fallbackName;
                };
                when (uri.authority) {
                    "com.android.externalstorage.documents" -> {
                        val parts = documentId.split(':', limit = 2);
                        if (parts.size != 2)
                            fallbackName;
                        else {
                            val storage = if (parts[0] == "primary") "Internal storage" else "Storage (${parts[0]})";
                            listOf(storage, parts[1]).filter { it.isNotEmpty() }.joinToString("/");
                        }
                    }
                    "com.android.providers.downloads.documents" -> {
                        if (documentId.startsWith("raw:"))
                            readableLocalPath(documentId.removePrefix("raw:"));
                        else if (documentId == "downloads")
                            "Downloads";
                        else
                            "Downloads/$fallbackName";
                    }
                    else -> fallbackName;
                }
            }
            else -> fallbackName;
        }
    }
    catch (ex: IllegalArgumentException) {
        fallbackName;
    }
}

private fun readableLocalPath(path: String): String {
    for (root in listOf("/storage/emulated/0", "/sdcard")) {
        if (path == root || path.startsWith("$root/"))
            return "Internal storage" + path.removePrefix(root);
    }
    return path;
}
