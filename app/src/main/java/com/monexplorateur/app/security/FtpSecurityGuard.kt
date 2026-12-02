package com.monexplorateur.app.security

import java.io.File

object FtpSecurityGuard {

    fun resoudreCheminAutorise(
        racineFtp: File,
        cheminRelatifOuAbsolu: String
    ): Result<File> {
        val nettoye = cheminRelatifOuAbsolu.trim().removePrefix("/")
        val cible = if (nettoye.isEmpty()) {
            racineFtp
        } else {
            File(racineFtp, nettoye)
        }

        return if (PathSecurityGuard.estDansRacine(cible, racineFtp)) {
            try {
                Result.success(File(cible.canonicalPath))
            } catch (e: Exception) {
                Result.failure(e)
            }
        } else {
            Result.failure(SecurityException("Chemin FTP hors de la racine autorisée"))
        }
    }

    fun autoriserEcriture(
        lectureSeule: Boolean,
        cible: File,
        racineFtp: File
    ): Result<Unit> {
        if (lectureSeule) {
            return Result.failure(SecurityException("Serveur FTP en mode lecture seule"))
        }
        return if (PathSecurityGuard.estDansRacine(cible, racineFtp)) {
            Result.success(Unit)
        } else {
            Result.failure(SecurityException("Écriture FTP hors de la racine autorisée"))
        }
    }
}
