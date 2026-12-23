param(
    [string]$ToolsDir = $(if ($env:MYUI_TOOLS_DIR) { $env:MYUI_TOOLS_DIR } else { "$PSScriptRoot\tools" }),
    [string]$BuildToolsDir = $(if ($env:MYUI_BUILD_TOOLS_DIR) { $env:MYUI_BUILD_TOOLS_DIR } else { $ToolsDir }),
    [string]$JavaBin = $(if ($env:MYUI_JAVA_BIN) { $env:MYUI_JAVA_BIN } elseif ($env:JAVA_HOME) { "$env:JAVA_HOME\bin" } else { "" }),
    [string]$Keystore = $(if ($env:MYUI_KEYSTORE) { $env:MYUI_KEYSTORE } else { "$PSScriptRoot\myui-enhance-release.p12" }),
    [string]$StorePass = $(if ($env:MYUI_STOREPASS) { $env:MYUI_STOREPASS } else { "myuienhance" }),
    [string]$KeyAlias = $(if ($env:MYUI_KEYALIAS) { $env:MYUI_KEYALIAS } else { "mario" }),
    [string]$CopyTo = $(if ($env:MYUI_COPY_TO) { $env:MYUI_COPY_TO } else { "" }),
    [string]$Version = "1.4.3"
)

$ErrorActionPreference = "Stop"

$proj = Split-Path -Parent $MyInvocation.MyCommand.Path
$build = "$proj\build"

$java = if ($JavaBin) { Join-Path $JavaBin "java.exe" } else { "java" }
$keytool = if ($JavaBin) { Join-Path $JavaBin "keytool.exe" } else { "keytool" }
$aapt2 = Join-Path $BuildToolsDir "aapt2.exe"
$zipalign = Join-Path $BuildToolsDir "zipalign.exe"
$androidJar = Join-Path $ToolsDir "android.jar"
$xposedApi = Join-Path $ToolsDir "api-82.jar"
$ecjJar = Join-Path $ToolsDir "ecj.jar"
$dxJar = Join-Path $ToolsDir "dx.jar"
$apksigJar = Join-Path $ToolsDir "apksig.jar"

foreach ($req in @($aapt2, $zipalign, $androidJar, $xposedApi, $ecjJar, $dxJar, $apksigJar)) {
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

# 7. Inject classes.dex
python -c "
import zipfile
with zipfile.ZipFile(r'$build\unsigned.apk', 'a', compression=zipfile.ZIP_DEFLATED) as z:
    z.write(r'$build\dex\classes.dex', 'classes.dex')
with zipfile.ZipFile(r'$build\unsigned.apk', 'r') as z:
    print('APK entries:', len(z.namelist()))
"
if ($LASTEXITCODE -ne 0) { throw "inject dex failed" }

# 8. Zipalign
& $zipalign -f -p 4 "$build\unsigned.apk" "$build\aligned.apk"
if ($LASTEXITCODE -ne 0) { throw "zipalign failed" }

# 9. Sign APK (v1 + v2 + v3) to ASCII temp path then copy to UTF-8 release name
$signedAscii = "$build\signed.apk"
& $java -cp "$build\signer_cls;$apksigJar" ApkSignHelper $Keystore $StorePass $KeyAlias "$build\aligned.apk" $signedAscii
if ($LASTEXITCODE -ne 0) { throw "ApkSignHelper failed" }

$outApk = "$proj\dist\myui系统增强-v$Version.apk"
Copy-Item -Force $signedAscii $outApk

if ($CopyTo) {
    Copy-Item -Force $outApk $CopyTo
}

Get-Item $outApk, $engineJar | Select-Object FullName, Length
