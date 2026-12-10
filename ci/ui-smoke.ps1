# For a CI runner: start cdpgate over a real Chrome, unlock it, ask for access with cdpg through the approval
# window, then drive the browser. Run on the JVM under the tracing agent, then on the native library.
param([Parameter(Mandatory)][ValidateSet('jvm', 'native')][string]$Mode, [string]$Pass = 'trialpassphrase')
$ErrorActionPreference = 'Stop'
$root = (Get-Location).Path
$out = (New-Item -ItemType Directory -Force "build\smoke\$Mode").FullName
Add-Type -AssemblyName System.Windows.Forms, System.Drawing
$shell = New-Object -ComObject WScript.Shell
function Shot($label) {
    $b = [System.Windows.Forms.SystemInformation]::VirtualScreen
    $bmp = New-Object System.Drawing.Bitmap $b.Width, $b.Height
    [System.Drawing.Graphics]::FromImage($bmp).CopyFromScreen($b.Location, [System.Drawing.Point]::Empty, $b.Size)
    $bmp.Save("$out\$label.png")
}
function Type-In($keys) { $null = $shell.AppActivate($gate.Id); Start-Sleep -Milliseconds 700; [System.Windows.Forms.SendKeys]::SendWait($keys) }

function Start-Program($which, $arguments, $label, $stdin) {
    $s = @{ PassThru = $true; RedirectStandardOutput = "$out\$label.out.txt"; RedirectStandardError = "$out\$label.err.txt" }
    if ($Mode -eq 'jvm') {
        $s.FilePath = (Get-Command java).Source
        if ($which -eq 'cdpgate') { $agent = "config-output-dir=$root\build\agent\app,config-write-period-secs=5"; $jar = "$root\app\target\cdpgate.jar" }
        else { $agent = "config-merge-dir=$root\build\agent\cli"; $jar = "$root\cli\target\cdpg.jar" }
        $all = @("-agentlib:native-image-agent=$agent", '--enable-native-access=ALL-UNNAMED', '-jar', $jar) + $arguments
    } else {
        $module = if ($which -eq 'cdpgate') { 'app' } else { 'cli' }
        $s.FilePath = "$root\$module\target\jr\release\$which.exe"
        $all = @("-Xjr:native.path=$root\build\native\cdpgate.dll") + $arguments
    }
    if ($all) { $s.ArgumentList = $all }
    if ($stdin) { $file = "$out\$label.in.txt"; [IO.File]::WriteAllText($file, $stdin); $s.RedirectStandardInput = $file }
    $p = Start-Process @s
    $null = $p.Handle   # without this ExitCode stays empty
    $p
}
# One cdpg call to its end; answers its stdout. -Approve answers the window it raises (F2, then the passphrase if asked).
function Cdpg($label, [string[]]$arguments, $stdin, [switch]$Approve) {
    # a tracing agent that was killed leaves its lock behind, and the next one refuses to run
    Remove-Item "$root\build\agent\cli\.lock" -Force -ErrorAction SilentlyContinue
    $p = Start-Program 'cdpg' $arguments $label $stdin
    if ($Approve -and -not $p.WaitForExit(12000)) {
        Shot "$label-window"; Type-In '{F2}'
        if (-not $p.WaitForExit(6000)) { Shot "$label-after-f2"; Type-In "$Pass{ENTER}" }
    }
    if (-not $p.WaitForExit(60000)) { $p.Kill(); Shot "$label-hung"; throw "cdpg $label did not finish" }
    $text = Get-Content "$out\$label.out.txt" -Raw -ErrorAction SilentlyContinue
    Write-Host "--- cdpg $label (exit $($p.ExitCode))"; Write-Host $text
    Get-Content "$out\$label.err.txt" -ErrorAction SilentlyContinue | Select-Object -First 30 | Write-Host
    if ($p.ExitCode -ne 0) { throw "cdpg $label failed" }
    "$text"
}

$gate = Start-Program 'cdpgate' @() 'cdpgate'
try {
    Start-Sleep 15; Shot '1-unlock'
    Type-In "$Pass{ENTER}"
    Start-Sleep 20; Shot '2-unlocked'
    $profiles = Cdpg 'profiles' @('profiles')
    if ($profiles -notmatch 'running' -or $profiles -match 'NOT running' -or $profiles -notmatch 'Work\s+yes') { throw 'the browser is not running with the profile bound' }
    $scope = @('--profiles', 'Work', '--domains', 'example.com')
    $approve = Start-Program 'cdpg' (@('approve') + $scope + @('--minutes', '15')) 'approve'
    Start-Sleep 12; Shot '3-approval'
    Type-In '{F2}'
    if (-not $approve.WaitForExit(30000)) { Shot '4-not-approved'; $approve.Kill(); throw 'the approval window did not answer F2' }
    Get-Content "$out\approve.out.txt", "$out\approve.err.txt"
    if ($approve.ExitCode -ne 0) { throw 'approve failed' }
    $null = Cdpg 'create' (@('send', 'Target.createTarget', '--params-stdin') + $scope) '{"url":"https://example.com/"}'
    Start-Sleep 6
    $targets = Cdpg 'targets' (@('send', 'Target.getTargets') + $scope)
    $id = (($targets | ConvertFrom-Json).result.targetInfos | Where-Object { $_.type -eq 'page' -and $_.url -like 'https://example.com*' } | Select-Object -First 1).targetId
    if (-not $id) { throw 'no example.com tab among the targets' }
    $title = Cdpg 'evaluate' (@('send', 'Runtime.evaluate', '--params-stdin', '--target', $id) + $scope) '{"expression":"document.title","returnByValue":true}'
    if ($title -notmatch 'Example Domain') { throw 'the page did not answer' }
    Shot '5-driven'
    $null = Cdpg 'grants' @('grants')
    $null = Cdpg 'busy' @('busy', 'vivaldi', '--json')
    $null = Cdpg 'inventory' @('inventory', 'list') -Approve
    $null = Cdpg 'memory' @('admin', 'memory') -Approve
    $null = Cdpg 'keyed' (@('send', 'Target.getTargets', '--key', 'trial') + $scope) -Approve
    Shot '6-keyed'
} finally {
    Shot '9-end'
    if (-not $gate.HasExited) { Stop-Process -Id $gate.Id -Force }
    Get-Process chrome -ErrorAction SilentlyContinue | Stop-Process -Force
    Get-Content "$out\cdpgate.out.txt", "$out\cdpgate.err.txt" -ErrorAction SilentlyContinue | Select-Object -First 60
}
$bad = Select-String -Path "$out\*.err.txt" -Pattern 'Unsupported\w*Error|Exception in thread|Missing\w*RegistrationError|NoSuchMethodError|NoSuchFieldError|ClassNotFoundException|UnsatisfiedLinkError'
if ($bad) { $bad | Select-Object -First 20; throw 'something is missing from the native image' }
