package uk.nathanwhite.betasapiens.startup

sealed interface StartupDependency<out T> {
    data class Ready<T>(val value: T) : StartupDependency<T>
    data class Failed(val message: String) : StartupDependency<Nothing>
}

/** Prevents optional local infrastructure failures from terminating the UI process. */
object StartupGuard {
    inline fun <T> capture(factory: () -> T): StartupDependency<T> = try {
        StartupDependency.Ready(factory())
    } catch (error: Throwable) {
        if (isFatal(error)) throw error
        StartupDependency.Failed(safeMessage(error))
    }

    fun isFatal(error: Throwable): Boolean = error is VirtualMachineError || error is ThreadDeath

    fun safeMessage(error: Throwable): String {
        val chain = generateSequence(error) { it.cause }.toList()
        return when {
            chain.any { it is UnsatisfiedLinkError || it is LinkageError } ->
                "Le composant de stockage sécurisé Android n’a pas pu démarrer."
            chain.any { it.javaClass.name.contains("KeyStore", ignoreCase = true) || it.javaClass.name.contains("AEADBadTag", ignoreCase = true) } ->
                "La clé du cache local est devenue illisible."
            else -> "Le cache local n’a pas pu démarrer."
        }
    }
}
