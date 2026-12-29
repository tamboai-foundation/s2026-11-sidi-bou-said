package ai.tambo.foundation.ngoma.services

import android.util.Base64
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** Hachage PBKDF2 avec sel aléatoire. Format stocké : "algo$itérations$sel$hash". */
object PasswordHasher {
    private const val ITERATIONS = 120_000
    private const val KEY_BITS = 256

    private fun b64(b: ByteArray): String = Base64.encodeToString(b, Base64.NO_WRAP)
    private fun unb64(s: String): ByteArray = Base64.decode(s, Base64.NO_WRAP)

    private fun derive(algo: String, password: String, salt: ByteArray, iterations: Int): ByteArray =
        SecretKeyFactory.getInstance(algo)
            .generateSecret(PBEKeySpec(password.toCharArray(), salt, iterations, KEY_BITS))
            .encoded

    private fun algo(): String = try {
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256"); "PBKDF2WithHmacSHA256"
    } catch (e: Exception) { "PBKDF2WithHmacSHA1" } // anciens Android (< API 26)

    fun hash(password: String): String {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val a = algo()
        val h = derive(a, password, salt, ITERATIONS)
        return "$a$$ITERATIONS$${b64(salt)}$${b64(h)}"
    }

    fun verify(password: String, stored: String): Boolean {
        val p = stored.split("$")
        if (p.size != 4) return false
        return try {
            val h = derive(p[0], password, unb64(p[2]), p[1].toInt())
            java.security.MessageDigest.isEqual(h, unb64(p[3]))
        } catch (e: Exception) { false }
    }
}