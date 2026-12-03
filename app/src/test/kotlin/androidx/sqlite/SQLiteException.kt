package androidx.sqlite

/**
 * Test only. The bundled SQLite throws this class when it exists (its JVM build) and Android's SQLException otherwise.
 * In the app's unit tests Android's classes are stubs that drop the message ("Error code: N, message: …"), so this
 * stand-in keeps the error codes the app reads (LocalErrors) as on a phone.
 */
class SQLiteException(message: String) : RuntimeException(message)
