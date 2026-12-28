param(
    [string]$ToolsDir = "$PSScriptRoot\tools",
    [string]$BuildToolsDir = $ToolsDir,
    [string]$JavaBin = $(if ($env:JAVA_HOME) { "$env:JAVA_HOME\bin" } else { "" }),
    [string]$Keystore = "$PSScriptRoot\myui-enhance-release.p12",
    [string]$StorePass = $(if ($env:MYUI_STOREPASS) { $env:MYUI_STOREPASS } else { "myuienhance" }),
    [string]$KeyAlias = "mario",
    [string]$CopyTo = "",
    [string]$Version = "1.8.0"
)
$ErrorActionPreference = "Stop"

$project = $PSScriptRoot
$build = Join-Path $project "build"
$dist = Join-Path $project "dist"
$java = if ($JavaBin) { Join-Path $JavaBin "java.exe" } else { "java" }
$javac = if ($JavaBin) { Join-Path $JavaBin "javac.exe" } else { "javac" }
$jar = if ($JavaBin) { Join-Path $JavaBin "jar.exe" } else { "jar" }
$keytool = if ($JavaBin) { Join-Path $JavaBin "keytool.exe" } else { "keytool" }
$aapt2 = Join-Path $BuildToolsDir "aapt2.exe"
$android = Join-Path $ToolsDir "android.jar"
$apksig = Join-Path $ToolsDir "apksig.jar"
$d8 = Join-Path $ToolsDir "r8.jar"

if (Test-Path -LiteralPath $build) {
    $resolvedBuild = (Resolve-Path -LiteralPath $build).Path
    if ($resolvedBuild -ne (Join-Path (Resolve-Path -LiteralPath $project).Path "build")) {
        throw "Unexpected build directory: $resolvedBuild"
    }
    Remove-Item -LiteralPath $resolvedBuild -Recurse -Force
}
New-Item -ItemType Directory -Force -Path "$build\gen","$build\classes","$build\dex","$build\signer","$build\engine\com\xiaodi\tripsync",$dist | Out-Null

$api = "$build\api.jar"
$service = "$build\service.jar"
$interfaces = "$build\interface.jar"
foreach ($name in "api","service","interface") {
    & python "$project\scripts\package_apk.py" extract "$ToolsDir\$name-102.0.0.aar" "$build\$name.jar"
    if ($LASTEXITCODE) { throw "Failed to extract libxposed $name" }
}

& $javac --release 8 -cp $apksig -d "$build\signer" "$project\scripts\ApkSignHelper.java"
if ($LASTEXITCODE) { throw "APK signer compilation failed" }
if (!(Test-Path -LiteralPath $Keystore)) {
    & $keytool -genkeypair -keystore $Keystore -storetype PKCS12 -storepass $StorePass -keypass $StorePass -alias $KeyAlias -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Mario, O=MYUI-System-Enhancer, C=CN"
    if ($LASTEXITCODE) { throw "Signing key generation failed" }
}

& $aapt2 compile --dir "$project\res" -o "$build\res.zip"
if ($LASTEXITCODE) { throw "Resource compilation failed" }
& $aapt2 link -I $android --manifest "$project\AndroidManifest.xml" --java "$build\gen" "$build\res.zip" -o "$build\resources.apk"
if ($LASTEXITCODE) { throw "Resource linking failed" }
$sources = @(Get-ChildItem "$project\src","$build\gen" -Recurse -Filter "*.java" | ForEach-Object FullName)
& $javac --release 17 -encoding UTF-8 -cp "$android;$api;$service;$interfaces" -d "$build\classes" $sources
if ($LASTEXITCODE) { throw "Module compilation failed" }

& $jar --create --file "$build\module-classes.jar" -C "$build\classes" .
if ($LASTEXITCODE) { throw "Module class packaging failed" }
& $java -cp $d8 com.android.tools.r8.D8 --min-api 31 --lib $android --classpath $api --output "$build\dex" "$build\module-classes.jar" $service $interfaces
if ($LASTEXITCODE) { throw "Module DEX compilation failed" }

Get-ChildItem "$build\classes\com\xiaodi\tripsync" -Filter "*.class" | Where-Object {
    $_.Name -like "Exporter*.class" -or $_.Name -like "PersonalTickets*.class" -or $_.Name -like "TripModel*.class"
} | Copy-Item -Destination "$build\engine\com\xiaodi\tripsync"
& $jar --create --file "$build\engine-classes.jar" -C "$build\engine" .
if ($LASTEXITCODE) { throw "TripSync class packaging failed" }
$engineJar = "$dist\tripsync-engine.jar"
& $java -cp $d8 com.android.tools.r8.D8 --min-api 31 --lib $android --output $engineJar "$build\engine-classes.jar"
if ($LASTEXITCODE) { throw "TripSync DEX compilation failed" }

& python "$project\scripts\package_apk.py" assemble "$build\resources.apk" "$build\dex" "$project\xposed" "$build\aligned.apk"
if ($LASTEXITCODE) { throw "APK assembly failed" }
$signed = "$build\signed.apk"
& $java -cp "$build\signer;$apksig" ApkSignHelper $Keystore $StorePass $KeyAlias "$build\aligned.apk" $signed
if ($LASTEXITCODE) { throw "APK signing failed" }
$outApk = "$dist\myui系统增强-v$Version.apk"
Copy-Item -LiteralPath $signed -Destination $outApk -Force
if ($CopyTo) { Copy-Item -LiteralPath $outApk -Destination $CopyTo -Force }
Get-Item -LiteralPath $outApk,$engineJar | Select-Object FullName,Length
