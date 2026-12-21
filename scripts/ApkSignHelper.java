import com.android.apksig.ApkSigner;
import java.io.File;
import java.io.FileInputStream;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class ApkSignHelper {
    public static void main(String[] args) throws Exception {
        if (args.length < 5) {
            System.err.println("Usage: ApkSignHelper <keystore> <storepass> <alias> <in.apk> <out.apk>");
            System.exit(1);
        }
        String ksPath = args[0];
        char[] pass = args[1].toCharArray();
        String alias = args[2];
        File inApk = new File(args[3]);
        File outApk = new File(args[4]);

        KeyStore ks = KeyStore.getInstance("PKCS12");
        try (FileInputStream fis = new FileInputStream(ksPath)) {
            ks.load(fis, pass);
        }
        PrivateKey pk = (PrivateKey) ks.getKey(alias, pass);
        Certificate[] chain = ks.getCertificateChain(alias);
        List<X509Certificate> certs = new ArrayList<>();
        for (Certificate c : chain) {
            certs.add((X509Certificate) c);
        }

        ApkSigner.SignerConfig config = new ApkSigner.SignerConfig.Builder(alias, pk, certs).build();
        ApkSigner signer = new ApkSigner.Builder(Collections.singletonList(config))
                .setInputApk(inApk)
                .setOutputApk(outApk)
                .setV1SigningEnabled(true)
                .setV2SigningEnabled(true)
                .setV3SigningEnabled(true)
                .setMinSdkVersion(31)
                .build();
        signer.sign();
        System.out.println("Signed APK -> " + outApk.getAbsolutePath());
    }
}
