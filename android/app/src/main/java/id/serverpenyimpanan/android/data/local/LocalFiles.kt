package id.serverpenyimpanan.android.data.local

import android.content.ContentResolver
import android.net.Uri
import id.serverpenyimpanan.android.data.api.FileCheckItem
import id.serverpenyimpanan.android.data.api.FileCheckRequest
import id.serverpenyimpanan.android.data.api.FileCheckResult
import id.serverpenyimpanan.android.data.api.ServerApi
import id.serverpenyimpanan.android.data.api.apiCall
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.security.MessageDigest

/** Sidik SHA-256 isi file (streaming, tidak dimuat utuh ke RAM). */
fun sha256Of(input: InputStream): String {
    val digest = MessageDigest.getInstance("SHA-256")
    val buf = ByteArray(256 * 1024)
    while (true) {
        val n = input.read(buf)
        if (n < 0) break
        digest.update(buf, 0, n)
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

suspend fun sha256Of(resolver: ContentResolver, uri: Uri): String? = withContext(Dispatchers.IO) {
    runCatching { resolver.openInputStream(uri)?.use { sha256Of(it) } }.getOrNull()
}

suspend fun sha256Of(file: File): String? = withContext(Dispatchers.IO) {
    runCatching { file.inputStream().use { sha256Of(it) } }.getOrNull()
}

/** Cek ke server per 500 item. Urutan hasil sama dengan urutan [items]. */
suspend fun checkOnServer(api: ServerApi, items: List<FileCheckItem>): List<FileCheckResult> {
    val out = ArrayList<FileCheckResult>(items.size)
    for (chunk in items.chunked(500)) {
        out += apiCall { api.checkFiles(FileCheckRequest(chunk)) }.items
    }
    return out
}
