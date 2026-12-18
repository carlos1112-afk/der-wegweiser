package der.wegweiser.georouter

import der.wegweiser.georouter.offline.ManifestSignatureVerifier
import der.wegweiser.georouter.offline.manifestSigningPayload
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.Signature
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ManifestSignatureVerifierTest {

    private fun newKeyPair(): KeyPair =
        KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()

    private fun publicKeyPem(pair: KeyPair): String =
        "-----BEGIN PUBLIC KEY-----\n" +
            Base64.getEncoder().encodeToString(pair.public.encoded) +
            "\n-----END PUBLIC KEY-----"

    private fun manifestBody(signature: String): String =
        """{"version":1,"signature":"$signature","packages":[]}"""

    private fun sign(body: String, privateKey: PrivateKey): String {
        val signer = Signature.getInstance(ManifestSignatureVerifier.ALGORITHM)
        signer.initSign(privateKey)
        signer.update(manifestSigningPayload(body).encodeToByteArray())
        return Base64.getEncoder().encodeToString(signer.sign())
    }

    @Test
    fun acceptsRsaSignatureOverCanonicalManifestWithoutSignatureField() {
        val pair = newKeyPair()
        val body = manifestBody("placeholder")
        val signature = sign(body, pair.private)
        assertTrue(ManifestSignatureVerifier.verify(body, signature, publicKeyPem(pair)))

        // Signaturfeld selbst ändert die signierte Nutzlast nicht.
        val otherSignature = manifestBody("another-signature-field")
        assertTrue(ManifestSignatureVerifier.verify(otherSignature, signature, publicKeyPem(pair)))
    }

    @Test
    fun rejectsTamperedManifestAndWrongKey() {
        val pair = newKeyPair()
        val body = manifestBody("placeholder")
        val signature = sign(body, pair.private)
        val tampered = manifestBody("placeholder").replace("\"version\":1", "\"version\":2")
        assertFalse(ManifestSignatureVerifier.verify(tampered, signature, publicKeyPem(pair)))
        assertFalse(ManifestSignatureVerifier.verify(body, signature, publicKeyPem(newKeyPair())))
    }

    @Test
    fun rejectsMissingSignatureOrKeyAndMalformedInput() {
        val pair = newKeyPair()
        val body = manifestBody("placeholder")
        val signature = sign(body, pair.private)
        assertFalse(ManifestSignatureVerifier.verify(body, "", publicKeyPem(pair)))
        assertFalse(ManifestSignatureVerifier.verify(body, signature, ""))
        assertFalse(ManifestSignatureVerifier.verify(body, "not-base64!!!", publicKeyPem(pair)))
        assertFalse(ManifestSignatureVerifier.verify("not json", signature, publicKeyPem(pair)))
    }
}
