$ErrorActionPreference='Stop'
Set-Location $PSScriptRoot
$app=(Resolve-Path '../..').Path
$sdk=Join-Path $env:LOCALAPPDATA 'Android/Sdk'
$bt=Join-Path $sdk 'build-tools/35.0.0'
$android=Join-Path $sdk 'platforms/android-35/android.jar'
function Run($exe,$arguments){ & $exe @arguments; if($LASTEXITCODE -ne 0){throw "$exe failed"} }
New-Item -ItemType Directory -Force build/classes,build/dex,build/package,build/assets | Out-Null
Run ffmpeg @('-hide_banner','-loglevel','error','-f','lavfi','-i','testsrc2=size=320x180:rate=30','-t','16','-an','-c:v','libx264','-preset','ultrafast','-pix_fmt','yuv420p','-f','mpegts','-y','build/assets/fixture.ts')
Run "$bt/aapt.exe" @('package','-f','-M','AndroidManifest.xml','-A','build/assets','-I',$android,'-F','build/unsigned.apk')
Run javac @('-encoding','UTF-8','--release','8','-classpath',"$android;$app/build/app-classes.jar;$app/deps/libvlc/classes.jar",'-d','build/classes','FailoverChecks.java')
Run jar @('cf','build/checks.jar','-C','build/classes','.')
Run "$bt/d8.bat" @('--min-api','21','--lib',$android,'--classpath',"$app/build/app-classes.jar",'--output','build/dex','build/checks.jar')
Copy-Item -LiteralPath build/dex/classes.dex -Destination build/package/classes.dex -Force
Push-Location build/package
try{Run "$bt/aapt.exe" @('add','../unsigned.apk','classes.dex')}finally{Pop-Location}
Run "$bt/zipalign.exe" @('-f','4','build/unsigned.apk','build/aligned.apk')
Run "$bt/apksigner.bat" @('sign','--ks',"$app/player-local.jks",'--ks-pass','pass:simplelive-local','--key-pass','pass:simplelive-local','--out','failover-checks.apk','build/aligned.apk')
