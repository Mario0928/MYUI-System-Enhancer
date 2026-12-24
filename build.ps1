param(
    [string]$ToolsDir = $(if ($env:MYUI_TOOLS_DIR) { $env:MYUI_TOOLS_DIR } else { "$PSScriptRoot\tools" }),
    [string]$BuildToolsDir = $(if ($env:MYUI_BUILD_TOOLS_DIR) { $env:MYUI_BUILD_TOOLS_DIR } else { $ToolsDir }),
    [string]$JavaBin = $(if ($env:MYUI_JAVA_BIN) { $env:MYUI_JAVA_BIN } elseif ($env:JAVA_HOME) { "$env:JAVA_HOME\bin" } else { "" }),
    [string]$Keystore = $(if ($env:MYUI_KEYSTORE) { $env:MYUI_KEYSTORE } else { "$PSScriptRoot\myui-enhance-release.p12" }),
    [string]$StorePass = $(if ($env:MYUI_STOREPASS) { $env:MYUI_STOREPASS } else { "myuienhance" }),
    [string]$KeyAlias = $(if ($env:MYUI_KEYALIAS) { $env:MYUI_KEYALIAS } else { "mario" }),
    [string]$CopyTo = $(if ($env:MYUI_COPY_TO) { $env:MYUI_COPY_TO } else { "" }),
    [string]$Version = "1.5.0"
)

$ErrorActionPreference = "Stop"

$proj = Split-Path -Parent $MyInvocation.MyCommand.Path
$build = "$proj\build"

$java = if ($JavaBin) { Join-Path $JavaBin "java.exe" } else { "java" }
$keytool = if ($JavaBin) { Join-Path $JavaBin "keytool.exe" } else { "keytool" }
$aapt2 = Join-Path $BuildToolsDir "aapt2.exe"
$androidJar = Join-Path $ToolsDir "android.jar"
$xposedApi = Join-Path $ToolsDir "api-82.jar"
$ecjJar = Join-Path $ToolsDir "ecj.jar"
$dxJar = Join-Path $ToolsDir "dx.jar"
$apksigJar = Join-Path $ToolsDir "apksig.jar"

foreach ($req in @($aapt2, $androidJar, $xposedApi, $ecjJar, $dxJar, $apksigJar)) {
    if (-not (Test-Path $req)) {
        throw "Missing required build tool: $req (pass -ToolsDir / -BuildToolsDir or set MYUI_TOOLS_DIR / MYUI_BUILD_TOOLS_DIR)"
    }
}

Remove-Item -Recurse -Force $build -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force -Path "$build\gen","$build\classes","$build\dex","$build\engine_cls\com\xiaodi\tripsync","$build\res_flat","$build\signer_cls","$proj\dist" | Out-Null

# 1. Compile ApkSignHelper
& $java -jar $ecjJar -8 -cp $apksigJar -d "$build\signer_cls" "$proj\scripts\ApkSignHelper.java"
if ($LASTEXITCODE -ne 0) { throw "ecj ApkSignHelper failed" }

# 2. Persistent local signing keystore (ignored by git)
if (-not (Test-Path $Keystore)) {
    & $keytool -genkeypair -keystore $Keystore -storetype PKCS12 -storepass $StorePass -keypass $StorePass -alias $KeyAlias -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Mario, O=MYUI-System-Enhancer, C=CN"
    if ($LASTEXITCODE -ne 0) { throw "keytool failed" }
}

# 3. Compile resources & link APK + generate R.java (before Java compile so AppWidget can use R.*)
& $aapt2 compile --dir "$proj\res" -o "$build\res_flat\res.zip"
if ($LASTEXITCODE -ne 0) { throw "aapt2 compile failed" }

& $aapt2 link -I $androidJar --manifest "$proj\AndroidManifest.xml" -A "$proj\assets" --java "$build\gen" "$build\res_flat\res.zip" -o "$build\unsigned.apk"
if ($LASTEXITCODE -ne 0) { throw "aapt2 link failed" }

# 4. Compile all Java sources + generated R.java
$sources = @()
$sources += Get-ChildItem "$proj\src" -Recurse -Filter "*.java" | ForEach-Object { $_.FullName }
$sources += Get-ChildItem "$build\gen" -Recurse -Filter "*.java" | ForEach-Object { $_.FullName }
& $java -jar $ecjJar -8 -encoding UTF-8 -cp "$androidJar;$xposedApi" -d "$build\classes" $sources
if ($LASTEXITCODE -ne 0) { throw "ecj compile failed" }

# 5. Dex all classes for APK
& $java -cp $dxJar com.android.dx.command.Main --dex --output="$build\dex\classes.dex" "$build\classes"
if ($LASTEXITCODE -ne 0) { throw "dx apk failed" }

# 6. Package tripsync-engine.jar (dex jar for root app_process daemon)
$engineJar = "$proj\dist\tripsync-engine.jar"
Get-ChildItem "$build\classes\com\xiaodi\tripsync" -Filter "*.class" | Where-Object {
    $_.Name -like "Exporter*.class" -or $_.Name -like "PersonalTickets*.class" -or $_.Name -like "TripModel*.class"
} | Copy-Item -Destination "$build\engine_cls\com\xiaodi\tripsync" -Force
& $java -cp $dxJar com.android.dx.command.Main --dex --output="$engineJar" "$build\engine_cls"
if ($LASTEXITCODE -ne 0) { throw "dx tripsync-engine.jar failed" }

# 7. Inject classes.dex & 4KB page-align stored entries (Android 11+/16 compliant, no external zipalign needed)
@'
import sys, zipfile, struct, zlib
in_apk, dex_path, out_apk = sys.argv[1], sys.argv[2], sys.argv[3]
out_bytes = bytearray()
central_dir = bytearray()
entries = 0

def add_entry(fn, raw, comp_type):
    global entries
    fn_b = fn.encode('utf-8')
    crc = zlib.crc32(raw) & 0xffffffff
    if comp_type == zipfile.ZIP_DEFLATED:
        co = zlib.compressobj(zlib.Z_DEFAULT_COMPRESSION, zlib.DEFLATED, -15)
        comp = co.compress(raw) + co.flush()
    else:
        comp_type = zipfile.ZIP_STORED
        comp = raw
    local_off = len(out_bytes)
    extra = b''
    if comp_type == zipfile.ZIP_STORED:
        rem = (local_off + 30 + len(fn_b)) % 4096
        if rem != 0:
            extra = b'\x00' * (4096 - rem)
    out_bytes.extend(struct.pack('<IHHHHHIIIHH', 0x04034b50, 20, 0x0800, comp_type, 0, 0, crc, len(comp), len(raw), len(fn_b), len(extra)))
    out_bytes.extend(fn_b + extra + comp)
    central_dir.extend(struct.pack('<IHHHHHHIIIHHHHHII', 0x02014b50, 20, 20, 0x0800, comp_type, 0, 0, crc, len(comp), len(raw), len(fn_b), 0, 0, 0, 0, 0, local_off))
    central_dir.extend(fn_b)
    entries += 1

with zipfile.ZipFile(in_apk, 'r') as zin:
    for info in zin.infolist():
        ct = zipfile.ZIP_STORED if info.filename == 'resources.arsc' else info.compress_type
        add_entry(info.filename, zin.read(info.filename), ct)

with open(dex_path, 'rb') as f:
    add_entry('classes.dex', f.read(), zipfile.ZIP_DEFLATED)

cd_off = len(out_bytes)
out_bytes.extend(central_dir)
out_bytes.extend(struct.pack('<IHHHHIIH', 0x06054b50, 0, 0, entries, entries, len(central_dir), cd_off, 0))
with open(out_apk, 'wb') as fout:
    fout.write(out_bytes)
print(f'APK entries: {entries}, aligned size={len(out_bytes)}')
'@ | python - "$build\unsigned.apk" "$build\dex\classes.dex" "$build\aligned.apk"
if ($LASTEXITCODE -ne 0) { throw "inject/align dex failed" }

# 8. Sign APK (v1 + v2 + v3) to ASCII temp path then copy to UTF-8 release name
$signedAscii = "$build\signed.apk"
& $java -cp "$build\signer_cls;$apksigJar" ApkSignHelper $Keystore $StorePass $KeyAlias "$build\aligned.apk" $signedAscii
if ($LASTEXITCODE -ne 0) { throw "ApkSignHelper failed" }

$outApk = "$proj\dist\myui系统增强-v$Version.apk"
Copy-Item -Force $signedAscii $outApk

if ($CopyTo) {
    Copy-Item -Force $outApk $CopyTo
}

Get-Item $outApk, $engineJar | Select-Object FullName, Length
