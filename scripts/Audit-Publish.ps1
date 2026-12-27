[CmdletBinding()]
param([switch]$ReleaseCheck, [string]$Apk, [string]$ReportPath)
$ErrorActionPreference = 'Stop'
$moduleRoot = [System.IO.Path]::GetFullPath((Split-Path -Parent $PSScriptRoot))
$privateRoot = Join-Path $moduleRoot '.local'
if (-not $ReportPath) { $ReportPath = Join-Path $privateRoot 'publish-prep/audit-current.json' }
$ReportPath = [System.IO.Path]::GetFullPath($ReportPath)
if (-not $ReportPath.StartsWith($privateRoot + [System.IO.Path]::DirectorySeparatorChar, [StringComparison]::OrdinalIgnoreCase)) {
    throw 'Keep audit reports under the ignored .local directory.'
}

# Report only kinds and locations. Never echo matched credentials or identifiers.
$issues = [System.Collections.Generic.List[object]]::new()
function Add-Issue([string]$Kind, [string]$File, [int]$Line = 0) {
    $issues.Add([pscustomobject]@{ Kind = $Kind; File = $File; Line = $Line })
}
$patterns = [ordered]@{
    PersonalPath = '(?i)\b[A-Z]:[\\/]Users[\\/][^\\/\s<>''"]+|/(?:Users|home)/[^/\s<>''"]+/'
    MachinePath = '(?i)\b[A-Z]:[\\/](?:dev|work|projects)[\\/]'
    DeviceSerial = '(?<![A-Za-z0-9_$])(?=[A-Z0-9]{14,20}(?![A-Za-z0-9_$]))(?=[A-Z0-9]*[A-Z])[0-9][A-Z0-9]{13,19}(?![A-Za-z0-9_$])'
    AdbTarget = '(?i)\badb(?:\.exe)?\s+-s\s+(?![<$\[{]|YOUR_|DEVICE_|SERIAL)[A-Za-z0-9][A-Za-z0-9._:-]{6,}'
    PrivateKey = '-----BEGIN (?:RSA |EC |OPENSSH )?PRIVATE KEY-----'
    AccessToken = '(?<!\w)(?:gh[pousr]_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,}|AKIA[A-Z0-9]{16})(?!\w)'
    EmailReview = '(?i)[A-Z0-9._%+-]+@[A-Z0-9.-]+\.[A-Z]{2,}'
    ChatReference = '(?:thread|codex)://|chatgpt\.com/(?:c|share)/'
}
function Test-PrivacyPattern([string]$Text, [string]$Kind) {
    foreach ($match in [regex]::Matches($Text, $patterns[$Kind])) {
        # A standard hexadecimal alphabet in library code is not a device ID.
        if ($Kind -eq 'DeviceSerial' -and $match.Value -eq '0123456789ABCDEF') { continue }
        return $true
    }
    return $false
}
$privateArtifact = '(?i)(^|/)(?:\.local|\.signing|\.gradle|\.kotlin|build|captures|shared_prefs)(/|$)|\.(?:p12|pfx|jks|keystore|pem|key|apk|aab|dex|log|mp4|hprof|jfr)$|(^|/)local\.properties$|(^|/)\.env(?:\.|$)'
$publicDocs = @('docs/PUBLISHING.md', 'docs/PRIVACY.md', 'docs/NOTIFICATION_CLOUD.md')
$files = @(& git -C $moduleRoot -c core.quotepath=false ls-files --cached --others --exclude-standard)
if ($LASTEXITCODE -ne 0) { throw 'Cannot enumerate candidate Git files.' }
# Before staging, --cached still lists files removed from the working tree.
$deleted = @(& git -C $moduleRoot -c core.quotepath=false ls-files --deleted)
if ($LASTEXITCODE -ne 0) { throw 'Cannot enumerate working tree deletions.' }
$files = @($files | Where-Object { $_ -cnotin $deleted } | Sort-Object -Unique)
$utf8 = [System.Text.UTF8Encoding]::new($false, $true)
# Only the exact reviewed fonts and tile artwork may bypass text decoding.
$reviewedAssets = @{
    'app/src/main/assets/statusbar/SFProRoundedStatusBar.ttf' = 'B0E9E6A8C225FD2F0A76297C0308ABE7FED43574495F55EB732994D638BE8091'
    'app/src/main/assets/statusbar/SFUI-Network.ttf' = '2C4E8234B5AF99C4D731F38DA6169BD889B669E1D3BE96798E0249B8F204BAE7'
    'app/src/main/assets/tiles/AccessibilityHeadphoneLevelsControlCenter.png' = '93D3C1119F0011944DCB964A6D23B9A3F2F19AC5E4F94F553D868AC7C1B6E4BE'
    'app/src/main/assets/tiles/AccessibilityLiveListenControlCenter.png' = 'A5E23C6C2ABF4F705A24DA772755F18CE85FF3754616CD84290775C7A5BF87ED'
    'app/src/main/assets/tiles/AccessibilityMotionCuesControlCenter.png' = 'FF260B26256F8E6B74DCF7B7A7D19D5C0A360DEAD7A8AABF2586B82D4AD02559'
    'app/src/main/assets/tiles/AccessibilityNoiseLevelsControlCenter.png' = '93D3C1119F0011944DCB964A6D23B9A3F2F19AC5E4F94F553D868AC7C1B6E4BE'
    'app/src/main/assets/tiles/AccessibilityShorcuts.png' = '9BF43BC9F8E722F92619BBB0DA1BD4ABA0978508BC0AA698FE52A72075B0683A'
    'app/src/main/assets/tiles/AccessibilitySoundDetectionControlCenter.png' = '64FC20BF24C83527E2C0140098FD22196A1504EF20B3A655F6B57148D819ABF3'
    'app/src/main/assets/tiles/AccessibilityTextSize.png' = '3FC89F9D7CB74AE53F6089FD8928ED1C0D9F8A3FF0BE49E8D04883EE3C85F80F'
    'app/src/main/assets/tiles/AirDrop.png' = '008754ECD54CA4867C432FF4EBC29D35E69A01B236A9F7EE72C8FF5DC6A97B5B'
    'app/src/main/assets/tiles/AirPlayMirroring.png' = '291EF6B96B42EA7A29519D6FCF78F72D66EE3A0209863F2D1674D08C2D13284B'
    'app/src/main/assets/tiles/Airplane.png' = '8D08D349151890659BF6A7D8E170DE7C095CEFD2234D838B316E222A33D410C2'
    'app/src/main/assets/tiles/Alarm.png' = '29E155B3186DFCC977CACE7C7E24291E482ED6217007845E7198D7A1BC9210C7'
    'app/src/main/assets/tiles/Appearance.png' = '29B7BA705097E579B788D9BEEF3C82CE9B138F38087A205104F78C9EFB1E5F72'
    'app/src/main/assets/tiles/AudioConferenceControlCenter.png' = '9CA2A1897F3CFC9B593EE0E892A20FBB38EF0BDB7186AECD28AB229E6F906A5E'
    'app/src/main/assets/tiles/BackgroundSoundsCC.png' = 'A71F619F9C3E52572203E044791890C402CF1B9E39A2851C459401F1F2697C47'
    'app/src/main/assets/tiles/Bluetooth.png' = 'E9B3A1CA6FA5CB9DE0AB464DECC4BA8D5E87E7FBAD3CBFBC221F599B1F8D2255'
    'app/src/main/assets/tiles/Calculator.png' = 'DA9A7661C091B0A9F3C71A6030C37DA384ABDF1D66F6B0A2A1F2A4DAE646FF4E'
    'app/src/main/assets/tiles/Camera.png' = 'B72EBC8731DD353773D0D411E348DC3A79FFCD3CFAF6A7C5201AF7827DF49D0A'
    'app/src/main/assets/tiles/CellularData.png' = 'D107688B712F2E6DE7311AD1AFF438AE8CAF5462E2D86E05563F1110F8E188C5'
    'app/src/main/assets/tiles/ContinuousExpose.png' = '70E83DD507358922F51ADB0314D7ABB039523A254BAB6FC02FA8DE7D31CF10DE'
    'app/src/main/assets/tiles/DMCRRTSControlCenter.png' = 'CED0386B3E53CA729E0286759081402F33EB5FED00A1DB88DF8BC9C49785CDA1'
    'app/src/main/assets/tiles/FeedbackAssistant.png' = '2E682BF171D1E12B853B4AA02F485B6E60B7072342DE090B7BC75AB20E332262'
    'app/src/main/assets/tiles/Flashlight.png' = '8B2A819C6BC1446A8DF621B7197AF51FA762D29DCC75BDC27E712AFBA2E4F1FE'
    'app/src/main/assets/tiles/FocusUI.png' = 'EB1150BAED9AC3AA5A61009526C700FC18CAC4E5B4086E4C9BAE254179C72FC0'
    'app/src/main/assets/tiles/HeadphoneAccommodationsCC.png' = '0DD931785FD0A5EFDA29781DC8841FB4853782A178A797B8272D0E65BC08E283'
    'app/src/main/assets/tiles/HearingAids.png' = 'C31C7490343E69754C6429D132B41EA2926EC72311FDB62CFE8FFEF8A0758F11'
    'app/src/main/assets/tiles/HearingDevicesCC.png' = 'B640839AAE4FB5B2D791844E5753F4B7D7F112466D69E8F70399EA16508DFC9E'
    'app/src/main/assets/tiles/Hotspot.png' = 'EDB9AEE22E460F17E70F83E0E2DA58D7F9282D70D221BE53070E76B9D64A2D70'
    'app/src/main/assets/tiles/KeyboardBrightness.png' = '7579E0E011DBE84F95EAC8F0D69A9DB851F8946CAD9431B3FFF936A1FC19211C'
    'app/src/main/assets/tiles/LowPower.png' = '1647A042B7B5112B08A121AB87376B7FAE3C2EE81BA6233E0F54C163717A8DC2'
    'app/src/main/assets/tiles/Magnifier.png' = 'CF37A1B4D8A99E32D4F7E380B678D9643528E54705DA6A9408CBDF6BF9448272'
    'app/src/main/assets/tiles/Mute.png' = '5E4ADC82647FFEA278EC7897660907906DA3CF8391D8935AB707E53E2B2B7E0E'
    'app/src/main/assets/tiles/NFCControlCenter.png' = '1863A68B3562D0081C308703944368B53E66D78BBE5B08340F6F98137C8E08A8'
    'app/src/main/assets/tiles/NightShift.png' = '8CB10277739FC0DBAFCDB77F66AB50FCA443009F5FF4A3DE17D356171744D977'
    'app/src/main/assets/tiles/OrientationLock.png' = '396146C131E055F241AD760504D9822911E9BA4921F365CFA1414D3C6D5FB408'
    'app/src/main/assets/tiles/PerformanceTrace.png' = 'FFD45EDB9B526E86A4FA54838650A8E850B52A1C42C97F3FCB49C2ACEAF5629E'
    'app/src/main/assets/tiles/PingMyWatchControlCenterUI.png' = '22F4D2F502FD8667EB5FE5E749F775BCD036F787D2C0F15A6B69BE14CAE08862'
    'app/src/main/assets/tiles/QRCode.png' = 'A7CEF8D89FFBA9D0AB30C14B1A07948C1B2C8D4FA68CE49183758429CD884637'
    'app/src/main/assets/tiles/QuickNote.png' = '29E626D8E45F7D360C798CE3B875E7CA00DA58B0372EB1701822EF38E5A2DE7B'
    'app/src/main/assets/tiles/ReplayKit.png' = '8B98D60D8CFBE310FAB508E84870A7117B44DE6A2D1FA9E5F5D99B748CE57598'
    'app/src/main/assets/tiles/Satellite.png' = '7846BDA5816331C6977E2CCC1FEB02EE74291AF2E947E24EB594CC883BDEC2F4'
    'app/src/main/assets/tiles/Shazam.png' = '81A9A747A10C16197666342FECCFFE8E48582231CAB2F6F9684ECC24416AA6D4'
    'app/src/main/assets/tiles/SilenceCallsCCWidget.png' = '55DE543E4F83677DD4FFD975861B79035AEF7565166CECD0BAE1E6D0F072F54B'
    'app/src/main/assets/tiles/SpokenNotifications.png' = '4CBB8938FE101824F3EB443E6B763C1282AB9F10B941E8516174D009C4566ABE'
    'app/src/main/assets/tiles/Stopwatch.png' = 'D7CBE90E02664D6E758B1CA022EA2A9FC53E4939D8B03F80ECEFF0F107A2A86C'
    'app/src/main/assets/tiles/SystemQuickNote.png' = '3D04986D0AF00DE466927907AF6A47D4D3AD3B7B78EC5406E7DF23CFAB939969'
    'app/src/main/assets/tiles/TVRemote.png' = 'F853BA9135E95DFC2447EEF90F5BB4F542877DBA75427CF3535C14302FFFCE98'
    'app/src/main/assets/tiles/Timer.png' = 'F7C4396560BE7F8EF79F0396DC16E278E1D1B2E0C18BEE953F171D478448E547'
    'app/src/main/assets/tiles/TrueTone.png' = 'C5CE1A408488E389735026D419A79017B804F25A6339EA14659B164530284EED'
    'app/src/main/assets/tiles/VPN.png' = 'CF043E2C7C2BB55EB5B54DF2FBAF012643A5267E5125593C3BD9F906F609BDEC'
    'app/src/main/assets/tiles/VoiceMemos.png' = '79C672B6270340C9FF8DB76BDA4F330B288F92B5901F3DC77D5B6A1B8E89B12B'
    'app/src/main/assets/tiles/Wallet.png' = 'B8E1F5CB8E39843CF82D08BD2290842D4E42387D3CB91FDA4FC38D69E0505CDA'
    'app/src/main/assets/tiles/WiFi.png' = '07254ACCE500A7356854A27527C255987C121B14FAF9290C6F41524E8B62D93C'
}
foreach ($file in $files) {
    if ($file -match $privateArtifact -or $file.StartsWith('docs/') -and $file -notin $publicDocs) {
        Add-Issue 'PrivateArtifact' $file
    }
    $absolute = [System.IO.Path]::GetFullPath((Join-Path $moduleRoot $file))
    if (-not $absolute.StartsWith($moduleRoot + [System.IO.Path]::DirectorySeparatorChar, [StringComparison]::OrdinalIgnoreCase) -or
            -not (Test-Path -LiteralPath $absolute -PathType Leaf)) { throw 'Unexpected candidate Git path.' }
    if (([System.IO.File]::GetAttributes($absolute) -band [System.IO.FileAttributes]::ReparsePoint) -ne 0) {
        Add-Issue 'SymlinkReview' $file
        continue
    }
    if ($file -cin $reviewedAssets.Keys) {
        if ((Get-FileHash -LiteralPath $absolute -Algorithm SHA256).Hash -ne $reviewedAssets[$file]) {
            Add-Issue 'BinaryReview' $file
        }
        continue
    }
    if ($file -eq 'gradle/wrapper/gradle-wrapper.jar') { continue }
    try { $text = $utf8.GetString([System.IO.File]::ReadAllBytes($absolute)) }
    catch [System.Text.DecoderFallbackException] { Add-Issue 'BinaryReview' $file; continue }
    if ($text.Contains([char]0)) { Add-Issue 'BinaryReview' $file; continue }
    $lines = $text -split '\r?\n'
    foreach ($kind in $patterns.Keys) {
        for ($i = 0; $i -lt $lines.Length; $i++) {
            if (Test-PrivacyPattern $lines[$i] $kind) { Add-Issue $kind $file ($i + 1) }
        }
    }
}

$apkEntries = 0
if ($Apk) {
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    if (-not ('PublishAuditDex' -as [type])) {
        # Read the actual DEX string table, not random instruction bytes that can
        # accidentally resemble an address or device serial. No decompiler needed.
        Add-Type -TypeDefinition @'
using System;
using System.Text;
public static class PublishAuditDex {
    public static string Strings(byte[] data) {
        if (data.Length < 112 || Encoding.ASCII.GetString(data, 0, 4) != "dex\n")
            throw new ArgumentException("Unsupported DEX header");
        uint count = BitConverter.ToUInt32(data, 56), start = BitConverter.ToUInt32(data, 60);
        if ((ulong)start + (ulong)count * 4 > (ulong)data.Length)
            throw new ArgumentException("Invalid DEX string table");
        var result = new StringBuilder();
        for (uint i = 0; i < count; i++) {
            uint rawOffset = BitConverter.ToUInt32(data, checked((int)(start + i * 4)));
            if (rawOffset >= data.Length) throw new ArgumentException("Invalid DEX string offset");
            int offset = (int)rawOffset, bytes = 0;
            while (true) {
                if (offset >= data.Length || ++bytes > 5) throw new ArgumentException("Invalid DEX length");
                if ((data[offset++] & 128) == 0) break;
            }
            int end = Array.IndexOf(data, (byte)0, offset);
            if (end < offset) throw new ArgumentException("Unterminated DEX string");
            result.Append(Encoding.UTF8.GetString(data, offset, end - offset)).Append('\n');
        }
        return result.ToString();
    }
}
'@
    }
    $apkPath = (Resolve-Path -LiteralPath $Apk).Path
    $archive = [System.IO.Compression.ZipFile]::OpenRead($apkPath)
    try {
        foreach ($entry in $archive.Entries) {
            $apkEntries++
            if ($entry.FullName -match $privateArtifact) {
                # DEX is required inside the APK, not inside the source repository.
                if ($entry.FullName -notmatch '^classes\d*\.dex$' -and
                        $entry.FullName -ne 'META-INF/com/android/build/gradle/app-metadata.properties') {
                    Add-Issue 'ApkPrivateArtifact' $entry.FullName
                }
            }
            if ($entry.FullName -notmatch '^(?:classes\d*\.dex|resources\.arsc|assets/.+|AndroidManifest\.xml)$') { continue }
            $stream = $entry.Open()
            $buffer = [System.IO.MemoryStream]::new()
            try {
                $stream.CopyTo($buffer)
                $assetPath = 'app/src/main/' + $entry.FullName
                if ($assetPath -cin $reviewedAssets.Keys) {
                    # Font and image bytes can resemble serials. Check the entire
                    # packaged resource against the same reviewed digest as the source.
                    $buffer.Position = 0
                    if ((Get-FileHash -InputStream $buffer -Algorithm SHA256).Hash -ne $reviewedAssets[$assetPath]) {
                        Add-Issue 'ApkBinaryReview' $entry.FullName
                    }
                    continue
                }
                $data = $buffer.ToArray()
            }
            finally { $buffer.Dispose(); $stream.Dispose() }
            $texts = if ($entry.FullName -match '^classes\d*\.dex$') { @([PublishAuditDex]::Strings($data)) }
                else { @([System.Text.Encoding]::UTF8.GetString($data), [System.Text.Encoding]::Unicode.GetString($data)) }
            foreach ($text in $texts) {
                foreach ($kind in $patterns.Keys) {
                    if (Test-PrivacyPattern $text $kind) { Add-Issue ('Apk' + $kind) $entry.FullName }
                }
            }
        }
    } finally { $archive.Dispose() }
}

$gitName = & git -C $moduleRoot config --get user.name
$hasName = -not [string]::IsNullOrWhiteSpace($gitName)
$gitEmail = & git -C $moduleRoot config --get user.email
$hasEmail = -not [string]::IsNullOrWhiteSpace($gitEmail)
$noreply = $hasEmail -and $gitEmail -match '@users\.noreply\.github\.com$'
if ($ReleaseCheck) {
    if (-not (Test-Path -LiteralPath (Join-Path $moduleRoot 'LICENSE') -PathType Leaf)) { Add-Issue 'MissingLicense' 'LICENSE' }
    if (-not $hasName) { Add-Issue 'MissingGitAuthor' '(local Git configuration)' }
    if (-not $noreply) { Add-Issue 'GitEmailReview' '(local Git configuration)' }
}
$report = [pscustomobject]@{
    Files = $files.Count; ApkEntries = $apkEntries; ReleaseCheck = [bool]$ReleaseCheck
    GitNameConfigured = $hasName; GitEmailConfigured = $hasEmail; GitEmailUsesNoreply = [bool]$noreply
    Findings = @($issues.ToArray())
    Limits = 'Heuristic review only. Check Git history, public identity, licensing, screenshots and release assets separately.'
}
[System.IO.Directory]::CreateDirectory((Split-Path -Parent $ReportPath)) | Out-Null
[System.IO.File]::WriteAllText($ReportPath, ($report | ConvertTo-Json -Depth 5), [System.Text.UTF8Encoding]::new($false))
Write-Output "Reviewed $($files.Count) candidate Git files; $apkEntries APK entries; $($issues.Count) review items."
if ($issues.Count) { $issues | Format-Table Kind, File, Line -AutoSize; throw 'Publish audit has unresolved review items. Values were not printed.' }
Write-Output 'No configured privacy patterns matched. Manual review and publication decisions are still required.'
