package ru.nc777.kartnitsa

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.util.UUID
import ru.nc777.kartnitsa.domain.PhotoCleanupPolicy

object PhotoStorage {
    private const val DIRECTORY = "card_photos"

    fun createUri(context: Context): Uri {
        val directory = File(context.filesDir, DIRECTORY).apply { check(mkdirs() || isDirectory) }
        val file = File(directory, "card-${UUID.randomUUID()}.jpg")
        check(file.createNewFile()) { "Не удалось подготовить файл фотографии" }
        return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }

    fun deleteOwned(context: Context, uriValue: String?) {
        if (!PhotoCleanupPolicy.isOwned(uriValue)) return
        val uri = Uri.parse(uriValue)
        if (uri.authority != "${context.packageName}.fileprovider") return
        val name = uri.lastPathSegment?.substringAfterLast('/') ?: return
        if (!name.matches(Regex("card-[0-9a-f-]+\\.jpg"))) return
        File(File(context.filesDir, DIRECTORY), name).delete()
    }

    fun existingNames(context: Context): Set<String> =
        File(context.filesDir, DIRECTORY).listFiles()?.filter(File::isFile)?.map(File::getName)?.toSet().orEmpty()

    fun deleteName(context: Context, name: String) {
        if (name.matches(Regex("card-[0-9a-f-]+\\.jpg"))) File(File(context.filesDir, DIRECTORY), name).delete()
    }

    // --- Временные файлы для OCR (cacheDir, не участвуют в жизненном цикле фото карты) ---
    fun createOcrUri(context: Context): Uri {
        val directory = File(context.cacheDir, "ocr").apply { check(mkdirs() || isDirectory) }
        val file = File(directory, "ocr-${UUID.randomUUID()}.jpg")
        check(file.createNewFile()) { "Не удалось подготовить файл распознавания" }
        return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }

    fun deleteOcrUri(context: Context, uriValue: String?) {
        if (uriValue == null) return
        val uri = Uri.parse(uriValue)
        if (uri.authority != "${context.packageName}.fileprovider") return
        val name = uri.lastPathSegment?.substringAfterLast('/') ?: return
        if (!name.matches(Regex("ocr-[0-9a-f-]+\\.jpg"))) return
        File(File(context.cacheDir, "ocr"), name).delete()
    }
}
