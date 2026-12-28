package uk.nathanwhite.betasapiens.data.local

/** Loads SQLCipher's JNI core before Room can create its first encrypted connection. */
object SqlCipherBootstrap {
    fun load() = loadWith(System::loadLibrary)

    internal fun loadWith(loader: (String) -> Unit) {
        loader("sqlcipher")
    }
}