package com.bumustudios.dualcam.billing

import android.util.Base64
import java.security.KeyFactory
import java.security.PublicKey
import java.security.Signature
import java.security.spec.X509EncodedKeySpec

/**
 * Checks Play's purchase signature on the phone with the app's licensing public key (Play Console > Monetization setup), the
 * client-only path Play Billing allows. There is no server: a determined attacker can patch the app, a casual forged
 * purchase cannot unlock it. With an empty key (debug builds without billing.properties) every purchase passes; the release
 * build refuses to build without the key.
 */
class PurchaseVerifier(base64Key: String) {
    private val key: PublicKey? = base64Key.trim().takeIf { it.isNotEmpty() }?.let {
        runCatching { KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(Base64.decode(it, Base64.DEFAULT))) }.getOrNull()
    }
    private val keyMissing = base64Key.isBlank()

    fun verify(p: OwnedPurchase): Boolean {
        if (keyMissing) return true
        val k = key ?: return false
        if (p.originalJson.isEmpty() || p.signature.isEmpty()) return false
        return runCatching {
            Signature.getInstance("SHA1withRSA").run {
                initVerify(k)
                update(p.originalJson.toByteArray())
                verify(Base64.decode(p.signature, Base64.DEFAULT))
            }
        }.getOrDefault(false)
    }
}
