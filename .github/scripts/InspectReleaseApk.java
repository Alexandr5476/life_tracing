import com.android.apksig.ApkVerifier;
import com.android.apksig.SigningCertificateLineage;
import com.android.apksig.apk.ApkSigningBlockNotFoundException;
import com.android.apksig.apk.ApkUtils;
import com.android.apksig.internal.apk.AndroidBinXmlParser;
import com.android.apksig.util.DataSource;
import com.android.apksig.util.DataSources;
import com.google.devrel.gmscore.tools.apk.arsc.ResourceConfiguration;
import com.google.devrel.gmscore.tools.apk.arsc.ResourceFile;
import com.google.devrel.gmscore.tools.apk.arsc.ResourceTableChunk;
import com.google.devrel.gmscore.tools.apk.arsc.ResourceValue;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteOrder;
import java.security.MessageDigest;
import java.security.cert.X509Certificate;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.ZipFile;

import static com.android.apksig.internal.apk.AndroidBinXmlParser.*;

/** Android SDK adapter used by verify_release_apk.py. Prints the inspected signer fingerprint. */
class InspectReleaseApk {
    private static final int MIN_SDK = 26;
    private static final String ANDROID = "http://schemas.android.com/apk/res/android";
    private static final Pattern JAR_SIGNATURE =
            Pattern.compile("META-INF/[^/]+\\.(SF|RSA|DSA|EC)", Pattern.CASE_INSENSITIVE);

    public static void main(String[] args) {
        try (var apk = new RandomAccessFile(args[0], "r"); var zip = new ZipFile(args[0])) {
            DataSource data = DataSources.asDataSource(apk);
            boolean hasJarSignature = checkZipEntries(zip);
            String signer = inspectSignature(data, hasJarSignature);
            inspectManifest(data, zip, args[1], args[2], args[3], Integer.parseInt(args[4]));
            System.out.println(signer);
        } catch (Exception error) {
            System.err.println(error);
            System.exit(1);
        }
    }

    private static boolean checkZipEntries(ZipFile zip) throws IOException {
        var names = new HashSet<String>();
        boolean hasJarSignature = false;
        var entries = zip.entries();
        while (entries.hasMoreElements()) {
            String name = entries.nextElement().getName();
            require(names.add(name), "Duplicate APK ZIP entry");
            hasJarSignature |= JAR_SIGNATURE.matcher(name).matches();
        }
        return hasJarSignature;
    }

    private static String inspectSignature(DataSource apk, boolean hasJarSignature) throws Exception {
        checkSigningBlock(apk);
        // When JAR signing is present, include pre-v2 Android in the check so apksig
        // examines those signers even when API 26 and newer would use v2 or v3.
        var result = new ApkVerifier.Builder(apk)
                .setMinCheckedPlatformVersion(hasJarSignature ? 23 : MIN_SDK)
                .build()
                .verify();
        require(result.isVerified() && !result.containsErrors(),
                "APK signature verification failed: " + result.getAllErrors());
        // A v3-only APK can report verified for the range, but API 26 cannot use v3.
        require(result.isVerifiedUsingV1Scheme() || result.isVerifiedUsingV2Scheme(),
                "API 26 requires a verified v1 or v2 signature");
        require(result.getSignerCertificates().size() == 1,
                "APK must have exactly one verified signer");
        X509Certificate signer = result.getSignerCertificates().get(0);
        require(result.getV1SchemeIgnoredSigners().isEmpty(), "Unexpected ignored JAR signer");
        require(!hasJarSignature || result.isVerifiedUsingV1Scheme(), "Unverified JAR signature");

        checkLineage(result.getSigningCertificateLineage(), signer);
        inspectV3(result.getV3SchemeSigners(), result.isVerifiedUsingV3Scheme(), signer, "v3");
        inspectV3(result.getV31SchemeSigners(), result.isVerifiedUsingV31Scheme(), signer, "v3.1");
        var v1 = result.getV1SchemeSigners();
        if (result.isVerifiedUsingV1Scheme() || !v1.isEmpty()) {
            requireSingleSigner(v1.stream().map(s -> s.getCertificate()).toList(), signer, "v1");
        }
        var v2 = result.getV2SchemeSigners();
        if (result.isVerifiedUsingV2Scheme() || !v2.isEmpty()) {
            requireSingleSigner(v2.stream().map(s -> s.getCertificate()).toList(), signer, "v2");
        }
        return HexFormat.of().withUpperCase().formatHex(
                MessageDigest.getInstance("SHA-256").digest(signer.getEncoded()));
    }

    private static void inspectV3(List<ApkVerifier.Result.V3SchemeSignerInfo> signers,
                                  boolean verified, X509Certificate signer, String scheme)
            throws IOException {
        for (var record : signers) {
            checkLineage(record.getSigningCertificateLineage(), signer);
        }
        if (verified || !signers.isEmpty()) {
            requireSingleSigner(signers.stream().map(s -> s.getCertificate()).toList(), signer, scheme);
        }
    }

    private static void checkLineage(SigningCertificateLineage lineage, X509Certificate signer)
            throws IOException {
        if (lineage != null) {
            requireSingleSigner(lineage.getCertificatesInLineage(), signer, "signing lineage");
        }
    }

    private static void requireSingleSigner(List<X509Certificate> certificates, X509Certificate signer,
                                            String scheme) throws IOException {
        require(certificates.size() == 1 && signer.equals(certificates.get(0)),
                "Unexpected or ambiguous signer in " + scheme);
    }

    private static void checkSigningBlock(DataSource apk) throws Exception {
        DataSource block;
        try {
            block = ApkUtils.findApkSigningBlock(apk).getContents();
        } catch (ApkSigningBlockNotFoundException absent) {
            return;
        }
        // apksig locates the block. Check its entry IDs for ambiguity because lookup by
        // scheme ID can return the first matching entry. apksig verifies the signatures.
        long end = block.size() - 24; // footer size (8) and magic (16)
        long offset = 8; // leading size
        var ids = new HashSet<Integer>();
        while (offset < end) {
            require(end - offset >= 12, "Truncated APK signing block entry");
            var header = block.getByteBuffer(offset, 12).order(ByteOrder.LITTLE_ENDIAN);
            long length = header.getLong();
            require(length >= 4 && length <= end - offset - 8, "Invalid APK signing block entry");
            require(ids.add(header.getInt()), "Duplicate APK signing block entry");
            offset += 8 + length;
        }
    }

    static void inspectManifest(DataSource apk, ZipFile zip, String packageId, String label,
                                String versionName, int versionCode) throws Exception {
        var xml = new AndroidBinXmlParser(ApkUtils.getAndroidManifest(apk));
        boolean manifest = false;
        boolean closed = false;
        boolean sdk = false;
        boolean application = false;
        for (int event = xml.next(); event != EVENT_END_DOCUMENT; event = xml.next()) {
            int depth = xml.getDepth();
            if (event == EVENT_END_ELEMENT && depth == 1) {
                require(manifest && "manifest".equals(xml.getName()) && xml.getNamespace().isEmpty(),
                        "Invalid manifest root");
                closed = true;
            }
            if (event != EVENT_START_ELEMENT) {
                continue;
            }
            require(!closed, "Multiple manifest roots");
            if (depth == 1) {
                require(!manifest && "manifest".equals(xml.getName()) && xml.getNamespace().isEmpty(),
                        "Invalid manifest root");
                manifest = true;
                require(packageId.equals(stringAttribute(xml, "", "package", 0)), "Wrong applicationId");
                require(versionName.equals(stringAttribute(xml, ANDROID, "versionName", 0x0101021c)),
                        "Wrong versionName");
                require(intAttribute(xml, "versionCode", 0x0101021b, 0) == versionCode
                                && intAttribute(xml, "versionCodeMajor", 0x01010576, 0) == 0,
                        "Wrong versionCode");
                require(attribute(xml, "", "split", 0) < 0 && attribute(xml, "", "configForSplit", 0) < 0,
                        "Split APK is unsupported");
                checkSplitRequirements(xml);
            } else if (depth == 2 && xml.getNamespace().isEmpty()) {
                switch (xml.getName()) {
                    case "uses-sdk" -> {
                        require(!sdk, "Duplicate uses-sdk");
                        sdk = true;
                        require(intAttribute(xml, "minSdkVersion", 0x0101020c, 0) == MIN_SDK
                                        && attribute(xml, ANDROID, "maxSdkVersion", 0x01010271) < 0,
                                "APK must support installation starting at API 26");
                    }
                    case "application" -> {
                        require(!application, "Duplicate application");
                        application = true;
                        requireFalse(xml, "debuggable", 0x0101000f);
                        requireFalse(xml, "testOnly", 0x01010272);
                        checkSplitRequirements(xml);
                        inspectLabel(xml, zip, packageId, label);
                    }
                    case "instrumentation", "uses-split" ->
                            throw new IOException("Instrumentation and split APKs are unsupported");
                    default -> { }
                }
            }
        }
        require(closed && application && sdk, "Missing required manifest declarations");
    }

    private static void checkSplitRequirements(AndroidBinXmlParser xml) throws Exception {
        requireFalse(xml, "isFeatureSplit", 0x0101055b);
        requireFalse(xml, "isSplitRequired", 0x01010591);
        require(attribute(xml, ANDROID, "requiredSplitTypes", 0x0101064e) < 0
                        && attribute(xml, ANDROID, "splitTypes", 0x0101064f) < 0,
                "Split APK is unsupported");
    }

    private static int attribute(AndroidBinXmlParser xml, String namespace, String name, int id)
            throws Exception {
        int match = -1;
        for (int index = 0; index < xml.getAttributeCount(); index++) {
            boolean sameName = name.equals(xml.getAttributeName(index))
                    && namespace.equals(xml.getAttributeNamespace(index));
            int actualId = xml.getAttributeNameResourceId(index);
            if (sameName || (id != 0 && actualId == id)) {
                require(match < 0 && sameName && actualId == id, "Ambiguous manifest attribute " + name);
                match = index;
            }
        }
        return match;
    }

    private static String stringAttribute(AndroidBinXmlParser xml, String namespace, String name, int id)
            throws Exception {
        int index = attribute(xml, namespace, name, id);
        require(index >= 0 && xml.getAttributeValueType(index) == VALUE_TYPE_STRING,
                "Missing or invalid manifest " + name);
        return xml.getAttributeStringValue(index);
    }

    private static int intAttribute(AndroidBinXmlParser xml, String name, int id, int defaultValue)
            throws Exception {
        int index = attribute(xml, ANDROID, name, id);
        if (index < 0) {
            return defaultValue;
        }
        require(xml.getAttributeValueType(index) == VALUE_TYPE_INT, "Invalid manifest " + name);
        return xml.getAttributeIntValue(index);
    }

    private static void requireFalse(AndroidBinXmlParser xml, String name, int id) throws Exception {
        int index = attribute(xml, ANDROID, name, id);
        require(index < 0 || (xml.getAttributeValueType(index) == VALUE_TYPE_BOOLEAN
                        && !xml.getAttributeBooleanValue(index)), "APK must not declare " + name);
    }

    private static void inspectLabel(AndroidBinXmlParser xml, ZipFile zip, String packageId,
                                     String label) throws Exception {
        int index = attribute(xml, ANDROID, "label", 0x01010001);
        require(index >= 0, "Missing application label");
        if (xml.getAttributeValueType(index) == VALUE_TYPE_STRING) {
            require(label.equals(xml.getAttributeStringValue(index)), "Wrong application label");
            return;
        }
        require(xml.getAttributeValueType(index) == VALUE_TYPE_REFERENCE, "Invalid application label");
        int id = xml.getAttributeIntValue(index);
        var entry = zip.getEntry("resources.arsc");
        require(entry != null, "Missing packaged resources");
        try (var stream = zip.getInputStream(entry)) {
            var chunks = new ResourceFile(stream.readAllBytes()).getChunks();
            require(chunks.size() == 1 && chunks.get(0) instanceof ResourceTableChunk,
                    "Invalid packaged resource table");
            var table = (ResourceTableChunk) chunks.get(0);
            var packages = table.getPackages().stream().filter(p -> p.getId() == (id >>> 24)).toList();
            require(packages.size() == 1 && packageId.equals(packages.get(0).getPackageName()),
                    "Application label must reference a local resource");
            Set<ResourceConfiguration> configurations = new HashSet<>();
            boolean foundDefault = false;
            for (var type : packages.get(0).getTypeChunks((id >>> 16) & 0xff)) {
                var value = type.getEntries().get(id & 0xffff);
                if (value == null) {
                    continue;
                }
                var configuration = type.getConfiguration();
                require(configurations.add(configuration), "Duplicate application label resource");
                foundDefault |= configuration.isDefault();
                require("string".equals(type.getTypeName()) && !value.isComplex()
                                && value.value().type() == ResourceValue.Type.STRING
                                && label.equals(table.getStringPool().getString(value.value().data())),
                        "Wrong or unresolved application label resource");
            }
            require(foundDefault, "Missing default application label resource");
        }
    }

    private static void require(boolean condition, String message) throws IOException {
        if (!condition) {
            throw new IOException(message);
        }
    }
}
