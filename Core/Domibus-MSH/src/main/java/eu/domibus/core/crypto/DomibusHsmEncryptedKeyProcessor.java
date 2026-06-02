package eu.domibus.core.crypto;

import java.security.PrivateKey;
import java.security.spec.MGF1ParameterSpec;
import java.util.Arrays;
import java.util.Locale;

import javax.crypto.Cipher;
import javax.crypto.spec.OAEPParameterSpec;
import javax.crypto.spec.PSource;

import eu.domibus.api.pki.DomibusCertificateException;
import eu.domibus.api.property.DomibusPropertyProvider;
import org.bouncycastle.crypto.AsymmetricBlockCipher;
import org.bouncycastle.crypto.CipherParameters;
import org.bouncycastle.crypto.Digest;
import org.bouncycastle.crypto.digests.SHA1Digest;
import org.bouncycastle.crypto.digests.SHA224Digest;
import org.bouncycastle.crypto.digests.SHA256Digest;
import org.bouncycastle.crypto.digests.SHA384Digest;
import org.bouncycastle.crypto.digests.SHA512Digest;
import org.bouncycastle.crypto.encodings.OAEPEncoding;

import org.apache.wss4j.common.ext.WSSecurityException;
import org.apache.wss4j.dom.WSConstants;
import org.apache.wss4j.dom.WSDocInfo;
import org.apache.wss4j.dom.handler.RequestData;
import org.apache.wss4j.dom.processor.EncryptedKeyProcessor;
import org.apache.wss4j.dom.util.EncryptionUtils;
import org.apache.xml.security.encryption.XMLCipherUtil;
import org.w3c.dom.Element;

import static org.apache.wss4j.common.WSS4JConstants.KEYTRANSPORT_RSAOAEP;
import static org.apache.wss4j.common.WSS4JConstants.KEYTRANSPORT_RSAOAEP_XENC11;

/**
 * Extends {@link EncryptedKeyProcessor} to handle RSA-OAEP key unwrap for keys held by the JDK
 * built-in SunPKCS11 provider. SunPKCS11's {@code P11RSACipher} supports only NoPadding and
 * PKCS1Padding — it has no RSA-OAEP cipher implementation. The workaround performs the RSA private-key
 * operation as raw RSA ({@code CKM_RSA_X_509}) on the token and strips the OAEP padding in software
 * using BouncyCastle. All other key types (including LunaProvider HSM keys) use the standard path.
 */
public class DomibusHsmEncryptedKeyProcessor extends EncryptedKeyProcessor {

    private static final org.slf4j.Logger LOG =
            org.slf4j.LoggerFactory.getLogger(DomibusHsmEncryptedKeyProcessor.class);

    private final DomibusPropertyProvider domibusPropertyProvider;

    public DomibusHsmEncryptedKeyProcessor(DomibusPropertyProvider domibusPropertyProvider) {
        this.domibusPropertyProvider = domibusPropertyProvider;
    }

    @Override
    protected byte[] getAsymmetricDecryptedBytes(
            RequestData data,
            WSDocInfo wsDocInfo,
            String encryptedKeyTransportMethod,
            byte[] encryptedEphemeralKey,
            Element refList,
            Element encryptedKeyElement,
            PrivateKey privateKey
    ) throws WSSecurityException {
        if (domibusPropertyProvider.isHsmDomain()) {
            boolean isOaepTransport = KEYTRANSPORT_RSAOAEP.equals(encryptedKeyTransportMethod) || KEYTRANSPORT_RSAOAEP_XENC11.equals(encryptedKeyTransportMethod);
            String privateKeyType = privateKey == null ? "" : privateKey.getClass().getName();

            if (isOaepTransport && privateKeyType.startsWith("sun.security.pkcs11.")) {
                LOG.info("Get asymmetric decrypted bytes customized for HSM");
                String cryptoProvider = data.getDecCrypto() != null
                        ? data.getDecCrypto().getCryptoProvider() : null;
                return getSunPkcs11OaepDecryptedBytes(wsDocInfo, encryptedKeyTransportMethod,
                        encryptedEphemeralKey, refList, encryptedKeyElement, privateKey, cryptoProvider);
            }
            if (isOaepTransport) {
                throw new DomibusCertificateException("Unexpected private key type [" +  privateKeyType + "] for HSM domain");
            }
        }
        return super.getAsymmetricDecryptedBytes(data, wsDocInfo, encryptedKeyTransportMethod,
                encryptedEphemeralKey, refList, encryptedKeyElement, privateKey);
    }

    // SunPKCS11 (JDK built-in) has no RSA-OAEP cipher, so OAEP cannot be performed by the token
    // through the JCA Cipher API. The private-key operation is executed as raw RSA
    // (CKM_RSA_X_509, "RSA/ECB/NoPadding") on the token, and the OAEP padding is removed in
    // software with BouncyCastle. This requires the HSM token to allow raw RSA (CKM_RSA_X_509).
    private byte[] getSunPkcs11OaepDecryptedBytes(
            WSDocInfo wsDocInfo,
            String encryptedKeyTransportMethod,
            byte[] encryptedEphemeralKey,
            Element refList,
            Element encryptedKeyElement,
            PrivateKey privateKey,
            String cryptoProvider
    ) throws WSSecurityException {
        // raw RSA on the token
        byte[] encodedMessage;
        try {
            Cipher rawRsa;
            if (cryptoProvider == null) {
                rawRsa = Cipher.getInstance("RSA/ECB/NoPadding");
            } else {
                rawRsa = Cipher.getInstance("RSA/ECB/NoPadding", cryptoProvider);
            }
            rawRsa.init(Cipher.DECRYPT_MODE, privateKey);
            encodedMessage = rawRsa.doFinal(encryptedEphemeralKey);
        } catch (Exception ex) {
            LOG.debug("Raw RSA decryption on the PKCS#11 token failed", ex);
            throw new WSSecurityException(WSSecurityException.ErrorCode.FAILED_CHECK, ex);
        }

        // strip the OAEP padding in software
        try {
            String digestAlgorithm = EncryptionUtils.getDigestAlgorithm(encryptedKeyElement);
            String mgfAlgorithm = EncryptionUtils.getMGFAlgorithm(encryptedKeyElement);
            byte[] pSourceBytes = EncryptionUtils.getPSource(encryptedKeyElement);
            OAEPParameterSpec oaepParameterSpec = XMLCipherUtil.constructOAEPParameters(
                    encryptedKeyTransportMethod, digestAlgorithm, mgfAlgorithm, pSourceBytes);

            Digest hashDigest = toBouncyCastleDigest(oaepParameterSpec.getDigestAlgorithm());
            Digest mgf1Digest = toBouncyCastleDigest(
                    ((MGF1ParameterSpec) oaepParameterSpec.getMGFParameters()).getDigestAlgorithm());
            byte[] label;
            if (oaepParameterSpec.getPSource() instanceof PSource.PSpecified) {
                label = ((PSource.PSpecified) oaepParameterSpec.getPSource()).getValue();
            } else {
                label = new byte[0];
            }

            OAEPEncoding oaep = new OAEPEncoding(buildPassThroughCipher(encodedMessage),
                    hashDigest, mgf1Digest, label);
            oaep.init(false, null);
            return oaep.decodeBlock(encodedMessage, 0, encodedMessage.length);
        } catch (Exception ex) {
            LOG.debug("Software OAEP unpadding failed, returning random key"); // padding-oracle mitigation
            return getRandomKey(refList, wsDocInfo);
        }
    }

    /**
     * The token already performed the RSA primitive
     * Pass the resulting encoded message (k bytes, with leading 0x00) to BC's OAEP decoder
     * via a pass-through engine that drops the leading zero
     * to match BC's expected k-1 byte block layout
     */
    private static AsymmetricBlockCipher buildPassThroughCipher(byte[] encodedMessage) {
        final int blockSize = encodedMessage.length - 1;
        return new AsymmetricBlockCipher() {
            @Override
            public void init(boolean forEncryption, CipherParameters params) {

            }

            @Override
            public int getInputBlockSize()  {
                return encodedMessage.length;
            }

            @Override
            public int getOutputBlockSize() {
                return blockSize;
            }

            @Override
            public byte[] processBlock(byte[] in, int inOff, int inLen) {
                return Arrays.copyOfRange(in, inOff + 1, inOff + inLen);
            }
        };
    }

    private static Digest toBouncyCastleDigest(String jceDigestName) throws WSSecurityException {
        String normalized = jceDigestName.toUpperCase(Locale.ENGLISH).replace("-", "");
        switch (normalized) {
            case "SHA1":   return new SHA1Digest();
            case "SHA224": return new SHA224Digest();
            case "SHA256": return new SHA256Digest();
            case "SHA384": return new SHA384Digest();
            case "SHA512": return new SHA512Digest();
            default:
                throw new WSSecurityException(WSSecurityException.ErrorCode.UNSUPPORTED_ALGORITHM,
                        "unsupportedKeyTransp", new Object[]{"Unsupported OAEP digest: " + jceDigestName});
        }
    }
}
