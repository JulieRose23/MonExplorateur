package com.monexplorateur.app.security

import java.io.File

object PathSecurityGuard {

    fun estDansRacine(cible: File, racine: File): Boolean {
        return try {
            val cibleCanonique = File(cible.canonicalPath)
            val racineCanonique = File(racine.canonicalPath)
            val cibleStr = cibleCanonique.path
            val racineStr = racineCanonique.path

            cibleStr == racineStr || cibleStr.startsWith("$racineStr${File.separator}")
        } catch (_: Exception) {
            false
        }
    }

    fun verifierOperation(
        source: File,
        racineAutorisee: File,
        destination: File? = null
    ): Result<Unit> {
        if (!source.exists()) {
            return Result.failure(IllegalArgumentException("Chemin introuvable"))
        }
        if (!estDansRacine(source, racineAutorisee)) {
            return Result.failure(SecurityException("Source hors du périmètre autorisé"))
        }
        if (destination != null && !estDansRacine(destination, racineAutorisee)) {
            return Result.failure(SecurityException("Destination hors du périmètre autorisé"))
        }
        return Result.success(Unit)
    }

    fun verifierAvantSuppression(cible: File, racineAutorisee: File): Result<Unit> {
        return verifierOperation(
            source = cible,
            racineAutorisee = racineAutorisee
        )
    }

    fun verifierAvantDeplacement(
        source: File,
        dossierDestination: File,
        racineAutorisee: File
    ): Result<Unit> {
        val destinationFinale = File(dossierDestination, source.name)
        return verifierOperation(
            source = source,
            racineAutorisee = racineAutorisee,
            destination = destinationFinale
        )
    }
}
