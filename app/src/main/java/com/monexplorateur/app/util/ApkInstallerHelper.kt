package com.monexplorateur.app.util

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.monexplorateur.app.security.PathSecurityGuard
import java.io.File
import java.util.zip.ZipInputStream

object ApkInstallerHelper {

    private const val APK_MIME = "application/vnd.android.package-archive"

    fun lancerInstallationApk(context: Context, fichierApk: File): Boolean {
        if (!fichierApk.exists() || !fichierApk.isFile) {
            Toast.makeText(context, "Fichier introuvable", Toast.LENGTH_SHORT).show()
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

        return when (fichierApk.extension.lowercase()) {
            "apk" -> installerApkSimple(context, fichierApk)
            "apkm", "apks" -> installerArchiveSplitApk(context, fichierApk)
            else -> {
                Toast.makeText(context, "Format non pris en charge", Toast.LENGTH_SHORT).show()
                false
            }
        }
    }

    private fun installerApkSimple(context: Context, fichierApk: File): Boolean {
        val authority = "${context.packageName}.fileprovider"
        val uri: Uri = try {
            FileProvider.getUriForFile(context, authority, fichierApk)
        } catch (_: Exception) {
            try {
                val dossierStage = File(context.cacheDir, "shared/apk_stage").apply { mkdirs() }
                dossierStage.listFiles()?.forEach { it.delete() }
                val copieStage = File(dossierStage, fichierApk.name)
                if (!PathSecurityGuard.estDansRacine(copieStage, dossierStage)) {
                    Toast.makeText(context, "Nom de fichier APK invalide", Toast.LENGTH_SHORT).show()
                    return false
                }
                fichierApk.copyTo(copieStage, overwrite = true)
                FileProvider.getUriForFile(context, authority, copieStage)
            } catch (_: Exception) {
                Toast.makeText(context, "Impossible de préparer l'APK", Toast.LENGTH_SHORT).show()
                return false
            }
        }

        // Sans Intent.createChooser() pour conserver l'option système "Toujours" / "Une seule fois"
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, APK_MIME)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            clipData = ClipData.newRawUri(fichierApk.name, uri)
        }

        return try {
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            Toast.makeText(context, "Impossible de lancer l'installateur APK", Toast.LENGTH_SHORT).show()
            false
        }
    }

    private fun installerArchiveSplitApk(context: Context, archive: File): Boolean {
        val dossierExtract = File(context.cacheDir, "shared/apkm_extract_${System.currentTimeMillis()}")
        return try {
            dossierExtract.mkdirs()
            val apksExtraits = mutableListOf<File>()

            ZipInputStream(archive.inputStream().buffered()).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory && entry.name.endsWith(".apk", ignoreCase = true)) {
                        val nomPropre = File(entry.name).name
                        val cible = File(dossierExtract, nomPropre)
                        if (!PathSecurityGuard.estDansRacine(cible, dossierExtract)) {
                            throw SecurityException("Entrée ZIP invalide (Zip Slip bloqué)")
                        }
                        cible.outputStream().buffered().use { out -> zip.copyTo(out) }
                        apksExtraits.add(cible)
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }

            if (apksExtraits.isEmpty()) {
                Toast.makeText(context, "Aucun APK trouvé dans l'archive", Toast.LENGTH_SHORT).show()
                return false
            }

            val appContext = context.applicationContext
            val actionCallback = "${appContext.packageName}.ACTION_SPLIT_INSTALL_${System.currentTimeMillis()}"

            val receiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context, intent: Intent) {
                    val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
                    when (status) {
                        PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                            @Suppress("DEPRECATION")
                            val confirmIntent: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                            } else {
                                intent.getParcelableExtra(Intent.EXTRA_INTENT)
                            }
                            confirmIntent?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            if (confirmIntent != null) {
                                ctx.startActivity(confirmIntent)
                            }
                        }
                        PackageInstaller.STATUS_SUCCESS -> {
                            Toast.makeText(ctx, "Installation terminée", Toast.LENGTH_SHORT).show()
                            try { appContext.unregisterReceiver(this) } catch (_: Exception) {}
                        }
                        else -> {
                            val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "Échec de l'installation"
                            Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
                            try { appContext.unregisterReceiver(this) } catch (_: Exception) {}
                        }
                    }
                }
            }

            ContextCompat.registerReceiver(
                appContext,
                receiver,
                IntentFilter(actionCallback),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )

            val packageInstaller = appContext.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            val sessionId = packageInstaller.createSession(params)

            packageInstaller.openSession(sessionId).use { session ->
                apksExtraits.forEachIndexed { index, splitApk ->
                    splitApk.inputStream().buffered().use { input ->
                        session.openWrite("split_${index}_${splitApk.name}", 0, splitApk.length()).use { output ->
                            input.copyTo(output)
                            session.fsync(output)
                        }
                    }
                }

                val callbackIntent = Intent(actionCallback).apply { setPackage(appContext.packageName) }
                val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                } else {
                    PendingIntent.FLAG_UPDATE_CURRENT
                }
                val pendingIntent = PendingIntent.getBroadcast(appContext, sessionId, callbackIntent, flags)
                session.commit(pendingIntent.intentSender)
            }
            true
        } catch (_: Exception) {
            Toast.makeText(context, "Impossible d'installer l'archive APKM/APKS", Toast.LENGTH_SHORT).show()
            false
        } finally {
            dossierExtract.deleteRecursively()
        }
    }
}

