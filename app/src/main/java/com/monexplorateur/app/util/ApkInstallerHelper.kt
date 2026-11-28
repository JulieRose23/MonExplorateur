package com.monexplorateur.app.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File

object ApkInstallerHelper {

    private const val APK_MIME = "application/vnd.android.package-archive"

    fun lancerInstallationApk(context: Context, fichierApk: File): Boolean {
        if (!fichierApk.exists() || !fichierApk.isFile) {
            Toast.makeText(context, "Fichier APK introuvable", Toast.LENGTH_SHORT).show()
            return false
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            Toast.makeText(
                context,
                "Activez 'Installer des applications inconnues' pour MonExplorateur",
                Toast.LENGTH_LONG
            ).show()
            val settingsIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(settingsIntent)
            return false
        }

        val authority = "${context.packageName}.fileprovider"
        val uri: Uri = try {
            FileProvider.getUriForFile(context, authority, fichierApk)
        } catch (_: Exception) {
            Uri.fromFile(fichierApk)
        }

        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, APK_MIME)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            clipData = android.content.ClipData.newRawUri(fichierApk.name, uri)
        }

        return try {
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            Toast.makeText(context, "Impossible de lancer l'installateur APK", Toast.LENGTH_SHORT).show()
            false
        }
    }
}