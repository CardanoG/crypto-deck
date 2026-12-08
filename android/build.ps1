# Sestaví podepsané APK Crypto Deck pro Pixel 10 Pro bez Gradle (aapt2 + javac + d8 + apksigner).
$ErrorActionPreference = 'Stop'
$root = $PSScriptRoot
$sdk = "$env:LOCALAPPDATA\Android\Sdk"
$bt = "$sdk\build-tools\36.0.0"
$jar = "$sdk\platforms\android-36\android.jar"
$env:JAVA_HOME = "$env:LOCALAPPDATA\Android\jdk17"
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
$out = "$root\build"
$ver = ([xml](Get-Content "$root\AndroidManifest.xml")).manifest.versionName
$apk = Join-Path (Split-Path $root) "CryptoDeck-$ver.apk"
function Test-Step($name) { if ($LASTEXITCODE -ne 0) { throw "$name selhal ($LASTEXITCODE)" } }

if (Test-Path $out) { Remove-Item $out -Recurse -Force -Confirm:$false }
New-Item -ItemType Directory -Force "$out\classes" | Out-Null

# Webová část se bere z kořene projektu (stejný index.html jako na GitHub Pages).
$assets = "$root\assets"
if (Test-Path $assets) { Remove-Item $assets -Recurse -Force -Confirm:$false }
New-Item -ItemType Directory -Force $assets | Out-Null
Copy-Item (Join-Path (Split-Path $root) 'index.html') $assets

& "$bt\aapt2.exe" compile --dir "$root\res" -o "$out\res.zip"; Test-Step 'aapt2 compile'
& "$bt\aapt2.exe" link -o "$out\base.apk" -I $jar --manifest "$root\AndroidManifest.xml" -A $assets "$out\res.zip"; Test-Step 'aapt2 link'
$src = Get-ChildItem "$root\src" -Recurse -Filter *.java | ForEach-Object { $_.FullName }
& javac -encoding UTF-8 -nowarn -source 11 -target 11 -Xlint:-options -classpath $jar -d "$out\classes" $src; Test-Step 'javac'
$cls = Get-ChildItem "$out\classes" -Recurse -Filter *.class | ForEach-Object { $_.FullName }
& "$bt\d8.bat" --release --min-api 35 --lib $jar --output $out $cls; Test-Step 'd8'
Push-Location $out
& jar uf base.apk classes.dex; Test-Step 'jar'
Pop-Location
& "$bt\zipalign.exe" -f 4 "$out\base.apk" "$out\aligned.apk"; Test-Step 'zipalign'

# Podpisový klíč zůstává jen v tomto počítači (je v .gitignore); bez něj nepůjde aplikaci aktualizovat.
$ks = "$root\klic.jks"; $pwf = "$root\klic.heslo.txt"
if (-not (Test-Path $ks)) {
    [IO.File]::WriteAllText($pwf, [guid]::NewGuid().ToString('N'))
    $pw = [IO.File]::ReadAllText($pwf)
    & keytool -genkeypair -keystore $ks -storetype PKCS12 -storepass $pw -alias deck -keyalg RSA -keysize 2048 -validity 10000 -dname 'CN=Crypto Deck'; Test-Step 'keytool'
}
& "$bt\apksigner.bat" sign --ks $ks --ks-pass "file:$pwf" --out $apk "$out\aligned.apk"; Test-Step 'apksigner'
& "$bt\apksigner.bat" verify $apk; Test-Step 'verify'
Get-Item $apk | Select-Object FullName, Length
