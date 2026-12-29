import com.android.apksig.ApkVerifier;
import com.android.apksig.SigningCertificateLineage;
import com.android.apksig.apk.ApkSigningBlockNotFoundException;
import com.android.apksig.apk.ApkUtils;
import com.android.apksig.internal.apk.AndroidBinXmlParser;
import com.android.apksig.util.DataSource;
import com.android.apksig.util.DataSources;
import com.google.devrel.gmscore.tools.apk.arsc.Chunk;
import com.google.devrel.gmscore.tools.apk.arsc.PackageChunk;
import com.google.devrel.gmscore.tools.apk.arsc.ResourceConfiguration;
import com.google.devrel.gmscore.tools.apk.arsc.ResourceFile;
import com.google.devrel.gmscore.tools.apk.arsc.ResourceIdentifier;
import com.google.devrel.gmscore.tools.apk.arsc.ResourceTableChunk;
import com.google.devrel.gmscore.tools.apk.arsc.ResourceValue;
import com.google.devrel.gmscore.tools.apk.arsc.XmlCdataChunk;
import com.google.devrel.gmscore.tools.apk.arsc.XmlChunk;
import com.google.devrel.gmscore.tools.apk.arsc.XmlEndElementChunk;
import com.google.devrel.gmscore.tools.apk.arsc.XmlResourceMapChunk;
import com.google.devrel.gmscore.tools.apk.arsc.XmlStartElementChunk;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.MessageDigest;
import java.security.cert.X509Certificate;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.ZipFile;

import static com.android.apksig.internal.apk.AndroidBinXmlParser.*;
import static com.google.devrel.gmscore.tools.apk.arsc.ResourceValue.Type.*;

/** Android SDK adapter used by verify_release_apk.py. Prints the inspected signer fingerprint. */
class InspectReleaseApk {
    private static final int MIN_SDK = 26;
    private static final String ANDROID = "http://schemas.android.com/apk/res/android";
    private static final int NAME_ATTRIBUTE = 0x01010003;
    private static final int ICON_ATTRIBUTE = 0x01010002;
    private static final int ROUND_ICON_ATTRIBUTE = 0x0101052c;
    private static final String APPLICATION_CLASS = "com.alexandr5476.lifetracing.LifeTracingApplication";
    private static final String LAUNCHER_CLASS = "com.alexandr5476.lifetracing.MainActivity";
    private static final String DEADLINE_CLASS = "com.alexandr5476.lifetracing.runtime.RuntimeDeadlineReceiver";
    private static final String RECOVERY_CLASS = "com.alexandr5476.lifetracing.runtime.RuntimeRecoveryReceiver";
    private static final String NOTIFICATION_CLASS = "com.alexandr5476.lifetracing.runtime.RuntimeNotificationReceiver";
    private static final List<String> RECOVERY_ACTIONS = List.of(
            "android.intent.action.BOOT_COMPLETED",
            "android.intent.action.TIME_SET",
            "android.intent.action.TIMEZONE_CHANGED",
            "android.intent.action.MY_PACKAGE_REPLACED",
            "android.intent.action.LOCALE_CHANGED",
            "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED");
    private static final List<String> RUNTIME_PERMISSIONS = List.of(
            "android.permission.SCHEDULE_EXACT_ALARM",
            "android.permission.RECEIVE_BOOT_COMPLETED",
            "android.permission.VIBRATE",
            "android.permission.POST_NOTIFICATIONS");
    private static final Pattern JAR_SIGNATURE =
            Pattern.compile("META-INF/[^/]+\\.(SF|RSA|DSA|EC)", Pattern.CASE_INSENSITIVE);

    public static void main(String[] args) {
        try (var apk = new RandomAccessFile(args[0], "r"); var zip = new ZipFile(args[0])) {
            DataSource data = DataSources.asDataSource(apk);
            boolean hasJarSignature = checkZipEntries(zip);
            String signer = inspectSignature(data, hasJarSignature);
            inspectManifest(data, zip, args[1], args[2], args[3], Integer.parseInt(args[4]),
                    Integer.parseInt(args[5]));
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
                                String versionName, int versionCode, int targetSdk) throws Exception {
        var manifestBytes = ApkUtils.getAndroidManifest(apk);
        checkRawIdentityStrings(manifestBytes.slice());
        var xml = new AndroidBinXmlParser(manifestBytes);
        boolean manifest = false;
        boolean closed = false;
        boolean sdk = false;
        boolean application = false;
        var permissions = new HashSet<String>();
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
            } else if (depth == 2) {
                require(xml.getNamespace().isEmpty(), "Unexpected namespace on manifest element");
                switch (xml.getName()) {
                    case "uses-sdk" -> {
                        require(!sdk, "Duplicate uses-sdk");
                        sdk = true;
                        require(intAttribute(xml, "minSdkVersion", 0x0101020c, 0) == MIN_SDK
                                        && attribute(xml, ANDROID, "maxSdkVersion", 0x01010271) < 0,
                                "APK must support installation starting at API 26");
                        require(intAttribute(xml, "targetSdkVersion", 0x01010270, 0) == targetSdk,
                                "Missing or wrong targetSdkVersion, expected " + targetSdk);
                    }
                    case "application" -> {
                        require(!application, "Duplicate application");
                        application = true;
                        inspectApplication(xml, zip, packageId, label);
                    }
                    // Both SDK-23 spellings apply on the full supported installation range.
                    case "uses-permission", "uses-permission-sdk-23", "uses-permission-sdk-m" ->
                            inspectRuntimePermission(xml, permissions);
                    case "instrumentation", "uses-split" ->
                            throw new IOException("Instrumentation and split APKs are unsupported");
                    default -> { }
                }
            }
        }
        require(closed && application, "Missing required manifest declarations");
        require(sdk, "Missing uses-sdk with targetSdkVersion");
        for (String permission : RUNTIME_PERMISSIONS) {
            require(permissions.contains(permission), "Missing production runtime permission " + permission);
        }
    }

    private static void inspectRuntimePermission(AndroidBinXmlParser xml, Set<String> permissions) throws Exception {
        String name = stringAttribute(xml, ANDROID, "name", NAME_ATTRIBUTE);
        if (RUNTIME_PERMISSIONS.contains(name)) {
            require(permissions.add(name), "Duplicate production runtime permission " + name);
            // Require an unconditional declaration. Android supports SDK limits and device-feature
            // predicates (including nested elements), which can make a named permission ineffective.
            require(xml.getAttributeCount() == 1 && !nextChild(xml, xml.getDepth(), xml.getName()),
                    "Production runtime permission must be unconditional: " + name);
        }
    }

    private static void checkRawIdentityStrings(ByteBuffer manifest) throws IOException {
        // The platform reads the raw XML strings for package and intent action/category names.
        // apksig exposes typed strings, so require both views to agree on those attributes.
        var chunks = new ResourceFile(manifest).getChunks();
        require(chunks.size() == 1 && chunks.get(0) instanceof XmlChunk, "Invalid binary manifest");
        var tree = (XmlChunk) chunks.get(0);
        for (var chunk : tree.getChunks().values()) {
            if (!(chunk instanceof XmlStartElementChunk element)) {
                continue;
            }
            String tag = element.getName();
            for (var attribute : element.getAttributes()) {
                boolean identity = tag.equals("manifest") && attribute.namespace().isEmpty()
                        && attribute.name().equals("package");
                identity |= (tag.equals("action") || tag.equals("category"))
                        && ANDROID.equals(attribute.namespace()) && attribute.name().equals("name");
                if (identity) {
                    var typed = attribute.typedValue();
                    require(typed.type() == ResourceValue.Type.STRING && attribute.rawValueIndex() >= 0
                                    && attribute.rawValue().equals(tree.getString(typed.data())),
                            "Conflicting raw and typed manifest identity on " + tag);
                }
            }
        }
    }

    private static void inspectApplication(AndroidBinXmlParser xml, ZipFile zip, String packageId, String label)
            throws Exception {
        requireFalse(xml, "debuggable", 0x0101000f);
        requireFalse(xml, "testOnly", 0x01010272);
        checkSplitRequirements(xml);
        require(APPLICATION_CLASS.equals(componentClass(xml, packageId, "Application class")),
                "Wrong Application class");
        require(booleanAttribute(xml, "hasCode", 0x0101000c, true), "Application must have code");
        require(booleanAttribute(xml, "enabled", 0x0101000e, true), "Application must be enabled");
        boolean applicationRequiresPermission = requiresPermission(xml, false);
        var resources = readResources(zip);
        inspectLabel(readLabel(xml), resources, packageId, label, "application label");
        inspectLauncherIcon(xml, zip, resources, packageId);

        boolean foundLauncher = false;
        var runtimeReceivers = new HashSet<String>();
        var activityNames = new HashSet<String>();
        int depth = xml.getDepth();
        while (nextChild(xml, depth, "application")) {
            String element = xml.getName();
            switch (element) {
                case "activity", "activity-alias" -> {
                    String name = componentClass(xml, packageId, "Activity class");
                    require(activityNames.add(name), "Duplicate Activity identity");
                    boolean expected = LAUNCHER_CLASS.equals(name) && element.equals("activity");
                    if (expected) {
                        require(booleanAttribute(xml, "enabled", 0x0101000e, true), "Launcher must be enabled");
                        require(booleanAttribute(xml, "exported", 0x01010010, false), "Launcher must be exported");
                        require(!requiresPermission(xml, applicationRequiresPermission),
                                "Launcher must be accessible without a permission");
                        require(!hasIconOverride(xml), "Unexpected launcher Activity icon override");
                        var override = readLabel(xml);
                        if (override != null) {
                            inspectLabel(override, resources, packageId, label, "launcher Activity label");
                        }
                    }
                    foundLauncher |= inspectLauncherFilters(xml, resources, packageId, label, expected);
                }
                case "receiver" -> inspectRuntimeReceiver(xml, packageId, applicationRequiresPermission, runtimeReceivers);
                default -> { }
            }
        }
        require(foundLauncher, "Missing production launcher with a MAIN/LAUNCHER intent filter");
        require(runtimeReceivers.contains(DEADLINE_CLASS), "Missing production deadline receiver");
        require(runtimeReceivers.contains(RECOVERY_CLASS), "Missing production recovery receiver");
        require(runtimeReceivers.contains(NOTIFICATION_CLASS), "Missing production notification receiver");
    }

    private static void inspectRuntimeReceiver(AndroidBinXmlParser xml, String packageId, boolean inheritedPermission,
                                               Set<String> receivers) throws Exception {
        String name = componentClass(xml, packageId, "Receiver class");
        String role = switch (name) {
            case DEADLINE_CLASS -> "deadline";
            case RECOVERY_CLASS -> "recovery";
            case NOTIFICATION_CLASS -> "notification";
            default -> null;
        };
        if (role == null) {
            return;
        }
        String receiver = "production " + role + " receiver";
        require(receivers.add(name), "Duplicate " + receiver);
        require(booleanAttribute(xml, "enabled", 0x0101000e, true), "The " + receiver + " must be enabled");
        require(!booleanAttribute(xml, "exported", 0x01010010, true), "The " + receiver + " must be non-exported");
        require(!requiresPermission(xml, inheritedPermission), "The " + receiver + " must not require a sender permission");
        if (RECOVERY_CLASS.equals(name)) {
            inspectRecoveryFilters(xml);
        }
    }

    private static void inspectRecoveryFilters(AndroidBinXmlParser xml) throws Exception {
        var coveredActions = new HashSet<String>();
        int receiverDepth = xml.getDepth();
        while (nextChild(xml, receiverDepth, "receiver")) {
            if (!xml.getName().equals("intent-filter")) {
                continue;
            }
            var actions = new HashSet<String>();
            boolean matchesBroadcasts = true;
            int filterDepth = xml.getDepth();
            while (nextChild(xml, filterDepth, "intent-filter")) {
                switch (xml.getName()) {
                    case "action" -> actions.add(intentName(xml));
                    case "category" -> intentName(xml);
                    // The reviewed broadcasts match by action without a URI or MIME type.
                    default -> matchesBroadcasts = false;
                }
            }
            if (matchesBroadcasts) {
                coveredActions.addAll(actions);
            }
        }
        for (String action : RECOVERY_ACTIONS) {
            require(coveredActions.contains(action), "Missing applicable production recovery action " + action);
        }
    }

    private static boolean inspectLauncherFilters(AndroidBinXmlParser xml, ResourceTableChunk resources,
                                                  String packageId, String label, boolean expected) throws Exception {
        int componentDepth = xml.getDepth();
        String component = xml.getName();
        boolean found = false;
        while (nextChild(xml, componentDepth, component)) {
            if (!xml.getName().equals("intent-filter")) {
                continue;
            }
            var override = expected ? readLabel(xml) : null;
            boolean iconOverride = expected && hasIconOverride(xml);
            int filterDepth = xml.getDepth();
            boolean main = false;
            boolean launcher = false;
            boolean hasData = false;
            while (nextChild(xml, filterDepth, "intent-filter")) {
                switch (xml.getName()) {
                    case "action" -> main |= "android.intent.action.MAIN".equals(intentName(xml));
                    case "category" -> launcher |= "android.intent.category.LAUNCHER".equals(intentName(xml));
                    case "data" -> {
                        hasData = true;
                        requireFilterLeaf(xml);
                    }
                    case "uri-relative-filter-group" -> hasData = true;
                    default -> { }
                }
            }
            if (main && launcher) {
                require(expected, "Unexpected launcher Activity or alias");
                require(!found, "Duplicate production launcher intent filter");
                require(!hasData, "Production launcher intent filter must match an intent without data");
                require(!iconOverride, "Unexpected launcher intent-filter icon override");
                if (override != null) {
                    inspectLabel(override, resources, packageId, label, "launcher intent-filter label");
                }
                found = true;
            }
        }
        return found;
    }

    private static boolean nextChild(AndroidBinXmlParser xml, int parentDepth, String parent) throws Exception {
        for (int event = xml.next(); event != EVENT_END_DOCUMENT; event = xml.next()) {
            if (xml.getDepth() == parentDepth) {
                require(event == EVENT_END_ELEMENT && parent.equals(xml.getName()) && xml.getNamespace().isEmpty(),
                        "Invalid end element for " + parent);
                return false;
            }
            if (event == EVENT_START_ELEMENT && xml.getDepth() == parentDepth + 1) {
                require(xml.getNamespace().isEmpty(), "Unexpected namespace on child of " + parent);
                return true;
            }
        }
        throw new IOException("Unclosed manifest element " + parent);
    }

    private static String componentClass(AndroidBinXmlParser xml, String packageId, String subject) throws Exception {
        int index = attribute(xml, ANDROID, "name", NAME_ATTRIBUTE);
        require(index >= 0 && xml.getAttributeValueType(index) == VALUE_TYPE_STRING,
                "Missing or invalid " + subject);
        String name = xml.getAttributeStringValue(index);
        require(!name.isBlank(), "Empty " + subject);
        // Android's manifest parser prefixes leading-dot and unqualified class names.
        if (name.startsWith(".")) {
            return packageId + name;
        }
        return name.contains(".") ? name : packageId + "." + name;
    }

    private static String intentName(AndroidBinXmlParser xml) throws Exception {
        String name = stringAttribute(xml, ANDROID, "name", NAME_ATTRIBUTE);
        require(!name.isEmpty(), "Empty intent action or category name");
        requireFilterLeaf(xml);
        return name;
    }

    private static void requireFilterLeaf(AndroidBinXmlParser xml) throws Exception {
        require(!nextChild(xml, xml.getDepth(), xml.getName()), "Nested elements in intent filter action, category or data");
    }

    private static boolean requiresPermission(AndroidBinXmlParser xml, boolean inherited) throws Exception {
        int index = attribute(xml, ANDROID, "permission", 0x01010006);
        if (index < 0) {
            return inherited;
        }
        require(xml.getAttributeValueType(index) == VALUE_TYPE_STRING, "Invalid component permission");
        return !xml.getAttributeStringValue(index).isEmpty();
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
        int previousId = 0;
        boolean unmapped = false;
        for (int index = 0; index < xml.getAttributeCount(); index++) {
            boolean sameName = name.equals(xml.getAttributeName(index))
                    && namespace.equals(xml.getAttributeNamespace(index));
            int actualId = xml.getAttributeNameResourceId(index);
            // Android's typed attribute lookup walks IDs in order. AAPT2 puts
            // attributes with no resource ID after the sorted mapped attributes.
            if (actualId != 0) {
                require(!unmapped && Integer.compareUnsigned(actualId, previousId) > 0,
                        "Unsorted or duplicate manifest attribute resource IDs");
                previousId = actualId;
            } else {
                unmapped = true;
            }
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

    private static boolean booleanAttribute(AndroidBinXmlParser xml, String name, int id, boolean defaultValue)
            throws Exception {
        int index = attribute(xml, ANDROID, name, id);
        if (index < 0) {
            return defaultValue;
        }
        require(xml.getAttributeValueType(index) == VALUE_TYPE_BOOLEAN, "Invalid manifest " + name);
        return xml.getAttributeBooleanValue(index);
    }

    private record ManifestLabel(String literal, int resourceId) { }

    private static ManifestLabel readLabel(AndroidBinXmlParser xml) throws Exception {
        int index = attribute(xml, ANDROID, "label", 0x01010001);
        if (index < 0) {
            return null;
        }
        return switch (xml.getAttributeValueType(index)) {
            case VALUE_TYPE_STRING -> new ManifestLabel(xml.getAttributeStringValue(index), 0);
            case VALUE_TYPE_REFERENCE -> new ManifestLabel(null, xml.getAttributeIntValue(index));
            default -> throw new IOException("Invalid manifest label");
        };
    }

    private static void inspectLabel(ManifestLabel candidate, ResourceTableChunk resources, String packageId,
                                     String label, String subject) throws Exception {
        require(candidate != null, "Missing " + subject);
        if (candidate.literal() != null) {
            require(label.equals(candidate.literal()), "Wrong " + subject);
            return;
        }
        int id = candidate.resourceId();
        var resourcePackage = localResourcePackage(resources, id, packageId, subject);
        Set<ResourceConfiguration> configurations = new HashSet<>();
        boolean foundDefault = false;
        for (var type : resourcePackage.getTypeChunks((id >>> 16) & 0xff)) {
            var value = type.getEntries().get(id & 0xffff);
            if (value == null) {
                continue;
            }
            var configuration = type.getConfiguration();
            require(configurations.add(configuration), "Duplicate " + subject + " resource");
            foundDefault |= configuration.isDefault();
            require("string".equals(type.getTypeName()) && !value.isComplex()
                            && value.value().type() == STRING
                            && label.equals(resources.getStringPool().getString(value.value().data())),
                    "Wrong or unresolved " + subject + " resource");
        }
        require(foundDefault, "Missing default " + subject + " resource");
    }

    private static ResourceTableChunk readResources(ZipFile zip) throws IOException {
        var entry = zip.getEntry("resources.arsc");
        require(entry != null, "Missing packaged resources");
        try (var stream = zip.getInputStream(entry)) {
            var chunks = new ResourceFile(stream.readAllBytes()).getChunks();
            require(chunks.size() == 1 && chunks.get(0) instanceof ResourceTableChunk,
                    "Invalid packaged resource table");
            return (ResourceTableChunk) chunks.get(0);
        }
    }

    private static PackageChunk localResourcePackage(ResourceTableChunk resources, int id, String packageId,
                                                     String subject) throws IOException {
        var packages = resources.getPackages().stream().filter(p -> p.getId() == (id >>> 24)).toList();
        require(packages.size() == 1 && packageId.equals(packages.get(0).getPackageName()),
                "Expected a local resource for " + subject);
        return packages.get(0);
    }

    private static boolean hasIconOverride(AndroidBinXmlParser xml) throws Exception {
        return attribute(xml, ANDROID, "icon", ICON_ATTRIBUTE) >= 0
                || attribute(xml, ANDROID, "roundIcon", ROUND_ICON_ATTRIBUTE) >= 0;
    }

    private static void inspectLauncherIcon(AndroidBinXmlParser xml, ZipFile zip, ResourceTableChunk resources,
                                            String packageId) throws Exception {
        require(attribute(xml, ANDROID, "roundIcon", ROUND_ICON_ATTRIBUTE) < 0,
                "Unexpected application launcher round icon override");
        int index = attribute(xml, ANDROID, "icon", ICON_ATTRIBUTE);
        require(index >= 0 && xml.getAttributeValueType(index) == VALUE_TYPE_REFERENCE,
                "Missing or invalid application launcher icon");
        int id = xml.getAttributeIntValue(index);
        var resourcePackage = localResourcePackage(resources, id, packageId, "launcher icon");
        String file = null;
        for (var type : resourcePackage.getTypeChunks((id >>> 16) & 0xff)) {
            var value = type.getEntries().get(id & 0xffff);
            if (value == null) {
                continue;
            }
            require(file == null && type.getConfiguration().isDefault(),
                    "Unexpected launcher icon resource configuration");
            require("drawable".equals(type.getTypeName()) && "ic_launcher".equals(value.key())
                            && !value.isComplex() && value.value().type() == STRING,
                    "Wrong or unresolved launcher icon resource");
            file = resources.getStringPool().getString(value.value().data());
        }
        // AAPT2 can shorten the filename independently of the resource name.
        require(file != null && file.startsWith("res/") && file.endsWith(".xml"),
                "Unresolved launcher icon XML resource");
        var entry = zip.getEntry(file);
        require(entry != null && !entry.isDirectory(), "Unresolved launcher icon XML resource");
        try (var stream = zip.getInputStream(entry)) {
            inspectTimelineArtwork(stream.readAllBytes());
        }
    }

    private static final String WRONG_ARTWORK = "Packaged icon does not match the approved launcher artwork";

    private record VectorAttribute(String name, int id, ResourceValue.Type type, Object value) { }

    private static void inspectTimelineArtwork(byte[] artwork) throws IOException {
        var chunks = new ResourceFile(artwork).getChunks();
        require(chunks.size() == 1 && chunks.get(0) instanceof XmlChunk, WRONG_ARTWORK);
        var vector = (XmlChunk) chunks.get(0);
        var nodes = vector.getChunks().values();
        var maps = nodes.stream().filter(XmlResourceMapChunk.class::isInstance).toList();
        require(maps.size() == 1, WRONG_ARTWORK);
        var resourceMap = (XmlResourceMapChunk) maps.get(0);
        var elements = nodes.stream().filter(node -> node instanceof XmlStartElementChunk
                || node instanceof XmlEndElementChunk || node instanceof XmlCdataChunk).iterator();

        // Match the compiled vector's typed framework attributes against reviewed geometry.
        // Resource IDs, ZIP paths, source line numbers and string-pool indices can move at build time.
        checkVectorStart(elements, vector, resourceMap, "vector",
                new VectorAttribute("height", 0x01010155, DIMENSION, 0x3001), // 48dp
                new VectorAttribute("width", 0x01010159, DIMENSION, 0x3001),
                new VectorAttribute("viewportWidth", 0x01010402, FLOAT, Float.floatToIntBits(48)),
                new VectorAttribute("viewportHeight", 0x01010403, FLOAT, Float.floatToIntBits(48)));
        checkVectorStart(elements, vector, resourceMap, "path",
                new VectorAttribute("fillColor", 0x01010404, INT_COLOR_RGB8, 0xff14543b),
                new VectorAttribute("pathData", 0x01010405, STRING, "M24,2A22,22 0,1 0,24 46A22,22 0,1 0,24 2"));
        checkVectorEnd(elements, "path");
        checkVectorStart(elements, vector, resourceMap, "path",
                new VectorAttribute("pathData", 0x01010405, STRING, "M14,32L34,16"),
                new VectorAttribute("strokeColor", 0x01010406, INT_COLOR_RGB8, 0xffffffff),
                new VectorAttribute("strokeWidth", 0x01010407, FLOAT, Float.floatToIntBits(3)));
        checkVectorEnd(elements, "path");
        checkVectorStart(elements, vector, resourceMap, "path",
                new VectorAttribute("fillColor", 0x01010404, INT_COLOR_RGB8, 0xffffffff),
                new VectorAttribute("pathData", 0x01010405, STRING,
                        "M14,27.5A4.5,4.5 0,1 0,14 36.5A4.5,4.5 0,1 0,14 27.5Z "
                                + "M24,19.5A4.5,4.5 0,1 0,24 28.5A4.5,4.5 0,1 0,24 19.5Z "
                                + "M34,11.5A4.5,4.5 0,1 0,34 20.5A4.5,4.5 0,1 0,34 11.5Z"));
        checkVectorEnd(elements, "path");
        checkVectorEnd(elements, "vector");
        require(!elements.hasNext(), WRONG_ARTWORK);
    }

    private static void checkVectorStart(Iterator<Chunk> elements, XmlChunk vector, XmlResourceMapChunk resourceMap,
                                         String name, VectorAttribute... expectedAttributes) throws IOException {
        require(elements.hasNext(), WRONG_ARTWORK);
        var node = elements.next();
        require(node instanceof XmlStartElementChunk start && start.getNamespace().isEmpty()
                        && name.equals(start.getName()) && start.getAttributes().size() == expectedAttributes.length,
                WRONG_ARTWORK);
        // Android resolves framework styles by sorted resource ID, not by the displayed XML name.
        var attributes = ((XmlStartElementChunk) node).getAttributes();
        for (int i = 0; i < expectedAttributes.length; i++) {
            var expected = expectedAttributes[i];
            var actual = attributes.get(i);
            var typed = actual.typedValue();
            require(expected.name().equals(actual.name()) && ANDROID.equals(actual.namespace())
                            && resourceMap.hasResourceId(actual.nameIndex())
                            && ResourceIdentifier.create(expected.id()).equals(resourceMap.getResourceId(actual.nameIndex()))
                            && expected.type() == typed.type(), WRONG_ARTWORK);
            Object value = typed.type() == STRING ? vector.getString(typed.data()).replaceAll("\\s+", " ") : typed.data();
            require(expected.value().equals(value), WRONG_ARTWORK);
        }
    }

    private static void checkVectorEnd(Iterator<Chunk> elements, String name) throws IOException {
        require(elements.hasNext() && elements.next() instanceof XmlEndElementChunk end
                        && end.getNamespace().isEmpty() && name.equals(end.getName()), WRONG_ARTWORK);
    }

    private static void require(boolean condition, String message) throws IOException {
        if (!condition) {
            throw new IOException(message);
        }
    }
}
