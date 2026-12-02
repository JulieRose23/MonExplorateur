package com.monexplorateur.app.security

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File
import java.util.zip.ZipInputStream

object ApkInstallHelper {

    private const val APK_MIME = "application/vnd.android.package-archive"

    fun installerFichier(
        context: Context,
        fichier: File,
        racineAutorisee: File,
        actionResultatSession: String = "${context.packageName}.ACTION_INSTALL_RESULT"
    ): Result<Unit> {
        if (!fichier.exists() || !fichier.isFile) {
            return Result.failure(IllegalArgumentException("Fichier introuvable : ${fichier.name}"))
        }
        if (!PathSecurityGuard.estDansRacine(fichier, racineAutorisee)) {
            return Result.failure(SecurityException("Fichier APK/APKM hors du périmètre autorisé"))
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            val intentPerm = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intentPerm)
            return Result.failure(SecurityException("Autorisation d'installation requise dans les paramètres Android"))
        }

        return when (fichier.extension.lowercase()) {
            "apk" -> installerApkSimple(context, fichier)
            "apkm", "apks" -> installerArchiveSplitApk(context, fichier, actionResultatSession)
            else -> Result.failure(IllegalArgumentException("Format non pris en charge : .${fichier.extension}"))
        }
    }

    private fun installerApkSimple(context: Context, apk: File): Result<Unit> {
        return try {
            val dossierStage = File(context.cacheDir, "shared/apk_stage").apply { mkdirs() }
            dossierStage.listFiles()?.forEach { it.delete() }

            val fichierExpose = File(dossierStage, apk.name)
            if (!PathSecurityGuard.estDansRacine(fichierExpose, dossierStage)) {
                return Result.failure(SecurityException("Nom de fichier APK invalide"))
            }
            apk.copyTo(fichierExpose, overwrite = true)

            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                fichierExpose
            )

            // Sans Intent.createChooser() afin de conserver l'option "Toujours" du sélecteur système
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, APK_MIME)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(intent)
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun installerArchiveSplitApk(
        context: Context,
        archive: File,
        actionResultatSession: String
    ): Result<Unit> {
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
                            throw SecurityException("Entrée ZIP invalide (Zip Slip bloqué) : ${entry.name}")
                        }
                        cible.outputStream().buffered().use { out ->
                            zip.copyTo(out)
                        }
                        apksExtraits.add(cible)
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }

            if (apksExtraits.isEmpty()) {
                return Result.failure(IllegalStateException("Aucun fichier .apk trouvé dans ${archive.name}"))
            }

            val packageInstaller = context.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(
                PackageInstaller.SessionParams.MODE_FULL_INSTALL
            )
            val sessionId = packageInstaller.createSession(params)

            packageInstaller.openSession(sessionId).use { session ->
                apksExtraits.forEachIndexed { index, splitApk ->
                    splitApk.inputStream().buffered().use { input ->
                        session.openWrite("split_$index_${splitApk.name}", 0, splitApk.length()).use { output ->
                            input.copyTo(output)
                            session.fsync(output)
                        }
                    }
                }

                val callbackIntent = Intent(actionResultatSession).apply {
                    setPackage(context.packageName)
                }
                val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                } else {
                    PendingIntent.FLAG_UPDATE_CURRENT
                }
                val pendingIntent = PendingIntent.getBroadcast(
                    context,
                    sessionId,
                    callbackIntent,
                    flags
                )
                session.commit(pendingIntent.intentSender)
            }

            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            dossierExtract.deleteRecursively()
        }
    }
}
