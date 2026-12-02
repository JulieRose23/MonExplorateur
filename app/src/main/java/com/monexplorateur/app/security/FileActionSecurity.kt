package com.monexplorateur.app.security

import java.io.File

object FileActionSecurity {

    fun supprimerEnSecurite(
        cible: File,
        racineAutorisee: File
    ): Result<Unit> {
        val controle = PathSecurityGuard.verifierAvantSuppression(
            cible = cible,
            racineAutorisee = racineAutorisee
        )
        if (controle.isFailure) return controle

        return try {
            val ok = if (cible.isDirectory) cible.deleteRecursively() else cible.delete()
            if (ok) Result.success(Unit)
            else Result.failure(IllegalStateException("Impossible de supprimer l'élément"))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun deplacerEnSecurite(
        source: File,
        dossierDestination: File,
        racineAutorisee: File,
        ecraser: Boolean = false
    ): Result<Unit> {
        val destinationFinale = File(dossierDestination, source.name)
        val controle = PathSecurityGuard.verifierAvantDeplacement(
            source = source,
            dossierDestination = dossierDestination,
            racineAutorisee = racineAutorisee
        )
        if (controle.isFailure) return controle

        return try {
            if (!dossierDestination.exists() && !dossierDestination.mkdirs()) {
                return Result.failure(IllegalStateException("Impossible de créer le dossier de destination"))
            }
            if (source.renameTo(destinationFinale)) {
                Result.success(Unit)
            } else {
                source.copyTo(destinationFinale, overwrite = ecraser)
                if (source.isDirectory) source.deleteRecursively() else source.delete()
                Result.success(Unit)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun envoyerVersCorbeilleEnSecurite(
        source: File,
        racineStockage: File,
        dossierCorbeille: File
    ): Result<File> {
        if (!source.exists()) {
            return Result.failure(IllegalArgumentException("Élément introuvable"))
        }
        if (!PathSecurityGuard.estDansRacine(source, racineStockage)) {
            return Result.failure(SecurityException("Source hors du stockage autorisé"))
        }

        val cibleCorbeille = File(dossierCorbeille, source.name)
        if (!PathSecurityGuard.estDansRacine(cibleCorbeille, dossierCorbeille)) {
            return Result.failure(SecurityException("Destination corbeille invalide"))
        }

        return try {
            if (!dossierCorbeille.exists() && !dossierCorbeille.mkdirs()) {
                return Result.failure(IllegalStateException("Impossible de préparer la corbeille"))
            }
            if (source.renameTo(cibleCorbeille)) {
                Result.success(cibleCorbeille)
            } else {
                source.copyTo(cibleCorbeille, overwrite = false)
                if (source.isDirectory) source.deleteRecursively() else source.delete()
                Result.success(cibleCorbeille)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
