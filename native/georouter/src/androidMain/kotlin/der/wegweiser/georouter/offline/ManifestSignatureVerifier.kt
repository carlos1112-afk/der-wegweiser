package der.wegweiser.georouter.offline

import java.security.KeyFactory
import java.security.PublicKey
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/**
 * Echte RSA-Signaturprüfung für Offline-Paketmanifeste (SHA256withRSA, PKCS#1 v1.5).
 * Öffentlicher Schlüssel im X.509-PEM-Format. Ohne konfigurierten Schlüssel wird nichts akzeptiert.
 */
object ManifestSignatureVerifier {
    const val ALGORITHM = "SHA256withRSA"

    fun verify(body: String, signatureBase64: String, publicKeyPem: String): Boolean {
        if (signatureBase64.isBlank() || publicKeyPem.isBlank()) return false
        return try {
            val payload = manifestSigningPayload(body).encodeToByteArray()
            val signatureBytes = Base64.getDecoder().decode(signatureBase64)
            val verifier = Signature.getInstance(ALGORITHM)
            verifier.initVerify(parsePublicKey(publicKeyPem))
            verifier.update(payload)
            verifier.verify(signatureBytes)
        } catch (_: Exception) {
            false
        }
    }

    private fun parsePublicKey(pem: String): PublicKey {
        val cleaned = pem
            .replace("-----BEGIN PUBLIC KEY-----", "")
            .replace("-----END PUBLIC KEY-----", "")
            .filterNot { it.isWhitespace() }
        val bytes = Base64.getDecoder().decode(cleaned)
        return KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(bytes))
    }
}
