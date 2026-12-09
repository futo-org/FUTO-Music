package com.futo.music.files

import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.provider.DocumentsContract
import com.futo.music.states.StateApp
import java.io.BufferedReader
import java.io.InputStream

//Use this instead of DocumentFile, its slow AF.
class FastDocumentFile {

    val id: String;
    val uri: Uri;
    val name: String;
    val mimeType: String;
    val size: Long?;
    val lastModified: Long?;

    val isDirectory: Boolean get() = mimeType == DocumentsContract.Document.MIME_TYPE_DIR;

    constructor(docId: String, path: Uri, name: String, mimeType: String, size: Long? = null, lastModified: Long? = null) {
        this.id = docId;
        this.uri = path;
        this.name = name;
        this.mimeType = mimeType;
        this.size = size;
        this.lastModified = lastModified;
    }

    fun getFiles(): List<FastDocumentFile> {
        val resolver = StateApp.instance.activity()?.contentResolver ?: return listOf();

        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(uri, id);
        val result = ArrayList<FastDocumentFile>();

        val cursor = resolver.query(childrenUri, FAST_DOC_COLUMNS, null, null, null) ?: return result;

        cursor.use {
            while(cursor.moveToNext()) {
                val docId = cursor.getString(0);
                result.add(readFastDoc(DocumentsContract.buildDocumentUriUsingTree(uri, docId), cursor));
            }
        }

        return result.filter { !it.name.startsWith(".") }
    }
    fun findFile(name: String): FastDocumentFile? {
        val resolver = StateApp.instance.activity()?.contentResolver ?: return null;

        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(uri, id);
        val result = ArrayList<FastDocumentFile>();

        val cursor = resolver.query(childrenUri, FAST_DOC_COLUMNS, null, null, null) ?: return null;

        cursor.use {
            while(cursor.moveToNext()) {
                val docId = cursor.getString(0);
                val file = readFastDoc(DocumentsContract.buildDocumentUriUsingTree(uri, docId), cursor);
                if(file.name == name)
                    return file;
            }
        }

        return null;
    }

    fun readAsText(context: Context): String? {
        return context.contentResolver.openInputStream(uri)?.bufferedReader()?.use {
            it?.readText();
        };
    }
    fun <T> readAsStream(context: Context, handler: (str: InputStream)->T?): T? {
        return context.contentResolver.openInputStream(uri)?.use {
            return@use handler(it);
        };
    }


    companion object {
        val FAST_DOC_COLUMNS = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED);

        private fun readColumns(cursor: Cursor): FastDocumentFileColumns {
            return FastDocumentFileColumns(
                cursor.getString(0),
                cursor.getString(1),
                cursor.getString(2));
        }
        private fun readFastDoc(uri: Uri, cursor: Cursor): FastDocumentFile {
            return FastDocumentFile(
                cursor.getString(0),
                uri,
                cursor.getString(1),
                cursor.getString(2),
                cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE).takeIf { it >= 0 && !cursor.isNull(it) }?.let { cursor.getLong(it).takeIf { value -> value >= 0 } },
                cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED).takeIf { it >= 0 && !cursor.isNull(it) }?.let { cursor.getLong(it).takeIf { value -> value > 0 } });
        }


        fun fromUri(context: Context, uri: Uri): FastDocumentFile? {
            val documentUri = DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri));

            val cursor = context.contentResolver?.query(documentUri, FAST_DOC_COLUMNS, null, null, null) ?: return null;

            if(!cursor.moveToFirst()) {
                cursor.close();
                return null;
            }
            val doc = readFastDoc(uri, cursor);
            cursor.close();
            return doc;
        }
    }

    data class FastDocumentFileColumns(
        val id: String,
        val name: String,
        val mimeType: String
    )
}