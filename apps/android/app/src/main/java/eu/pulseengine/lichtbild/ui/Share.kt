package eu.pulseengine.lichtbild.ui

import android.app.WallpaperManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import android.widget.Toast
import androidx.core.content.FileProvider
import eu.pulseengine.lichtbild.LichtbildApp
import eu.pulseengine.lichtbild.data.Item
import eu.pulseengine.lichtbild.data.mediaUrl
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request

/** The file name an item is shared and saved under. */
private fun fileName(item: Item, type: String?): String {
    val ext = when {
        type == null -> if (item.isVideo) "mp4" else "jpg"
        type.contains("jpeg") -> "jpg"
        type.contains("heic") -> "heic"
        type.contains("png") -> "png"
        type.contains("quicktime") -> "mov"
        type.contains("mp4") -> "mp4"
        else -> type.substringAfter('/').take(5)
    }
    val stamp = item.taken.replace(Regex("[^0-9]"), "").take(14).ifEmpty { "lichtbild" }
    return "${stamp}_${item.id}.$ext"
}

/** Download an item's full file into the cache; its file and MIME type. */
private suspend fun fetch(context: Context, server: String, item: Item): Pair<File, String> = withContext(Dispatchers.IO) {
    val app = context.applicationContext as LichtbildApp
    val req = Request.Builder().url(mediaUrl(server, item.full)).build()
    app.mediaHttp.newCall(req).execute().use { r ->
        check(r.isSuccessful) { "HTTP ${r.code}" }
        val type = r.header("Content-Type")?.substringBefore(';')?.trim()
            ?: if (item.isVideo) "video/mp4" else "image/jpeg"
        val dir = File(context.cacheDir, "shared").apply { mkdirs() }
        val f = File(dir, fileName(item, type))
        f.outputStream().use { out -> r.body.byteStream().copyTo(out) }
        f to type
    }
}

private fun uri(context: Context, f: File): Uri =
    FileProvider.getUriForFile(context, context.packageName + ".files", f)

private fun toast(context: Context, text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

/** Send items to another app (messenger, mail, ...). */
suspend fun shareItems(context: Context, server: String, items: List<Item>) {
    if (items.isEmpty()) return
    if (items.size > 30) {
        toast(context, "Share at most 30 at once")
        return
    }
    val files = try {
        items.map { fetch(context, server, it) }
    } catch (e: Exception) {
        toast(context, "Couldn't load the picture to share")
        return
    }
    val uris = ArrayList(files.map { uri(context, it.first) })
    val types = files.map { it.second }.distinct()
    val type = types.singleOrNull() ?: if (types.all { it.startsWith("image/") }) "image/*" else "*/*"
    val send = if (uris.size == 1) {
        Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
    } else {
        Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
    }.setType(type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(send, null))
}

/** Save an item to the phone's own gallery (Pictures/lichtbild or Movies/lichtbild). */
suspend fun saveToPhone(context: Context, server: String, item: Item) {
    try {
        val (f, type) = fetch(context, server, item)
        withContext(Dispatchers.IO) {
            val video = type.startsWith("video/")
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, f.name)
                put(MediaStore.MediaColumns.MIME_TYPE, type)
                put(MediaStore.MediaColumns.RELATIVE_PATH, if (video) "Movies/lichtbild" else "Pictures/lichtbild")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val coll = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            val resolver = context.contentResolver
            val dest = resolver.insert(coll, values) ?: error("no place to save")
            resolver.openOutputStream(dest)!!.use { out -> f.inputStream().use { it.copyTo(out) } }
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            resolver.update(dest, values, null, null)
            f.delete()
        }
        toast(context, "Saved to this phone")
    } catch (e: Exception) {
        toast(context, "Couldn't save the picture")
    }
}

/** Open the system's crop-and-set screen for a photo as wallpaper. */
suspend fun setAsWallpaper(context: Context, server: String, item: Item) {
    try {
        val (f, _) = fetch(context, server, item)
        val u = uri(context, f)
        val intent = WallpaperManager.getInstance(context).getCropAndSetWallpaperIntent(u)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(intent)
    } catch (e: Exception) {
        // Some launchers have no crop screen: offer the generic "use as".
        runCatching {
            val (f, type) = fetch(context, server, item)
            val use = Intent(Intent.ACTION_ATTACH_DATA).setDataAndType(uri(context, f), type)
                .putExtra("mimeType", type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            context.startActivity(Intent.createChooser(use, "Set as"))
        }.onFailure { toast(context, "Couldn't set the wallpaper") }
    }
}
