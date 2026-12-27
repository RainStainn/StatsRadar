param([string]$ReleaseRoot)
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path $PSScriptRoot -Parent
. (Join-Path $PSScriptRoot 'paths.ps1')
$jdkRoot = Get-BedwarsJavaHome $projectRoot
if (!$ReleaseRoot) { $ReleaseRoot = Get-BedwarsReleaseRoot $projectRoot }
$java = Join-Path $jdkRoot 'bin\java.exe'
$javac = Join-Path $jdkRoot 'bin\javac.exe'
$jar = Join-Path $jdkRoot 'bin\jar.exe'
$testRoot = Join-Path $projectRoot ('build\test-' + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path (Join-Path $testRoot 'classes'),(Join-Path $testRoot 'dist') -Force | Out-Null
Get-ChildItem -LiteralPath (Join-Path $ReleaseRoot 'dist') -Filter '*.jar' | Copy-Item -Destination (Join-Path $testRoot 'dist')
$testSources = @(Get-ChildItem -LiteralPath (Join-Path $projectRoot 'tests') -Filter '*.java' -Recurse | Select-Object -ExpandProperty FullName)
$cp = "$(Join-Path $testRoot 'dist\core.jar');$(Join-Path $testRoot 'dist\bridge.jar');$(Join-Path $testRoot 'dist\agent.jar');$(Join-Path $testRoot 'dist\launcher.jar');$(Join-Path $testRoot 'dist\screens.jar')"
& $javac -encoding UTF-8 --release 17 -cp $cp -d (Join-Path $testRoot 'classes') @testSources
if ($LASTEXITCODE -ne 0) { throw 'Test compilation failed' }
@('Manifest-Version: 1.0','Premain-Class: TestAgent','Can-Retransform-Classes: true','') | Set-Content -LiteralPath (Join-Path $testRoot 'test.mf') -Encoding ascii
& $jar --create --file (Join-Path $testRoot 'test-agent.jar') --manifest (Join-Path $testRoot 'test.mf') -C (Join-Path $testRoot 'classes') TestAgent.class
if ($LASTEXITCODE -ne 0) { throw 'Test agent packaging failed' }

# Every test is its own JVM with its own data folder and uses no network port, so they can run side by side.
$classes = Join-Path $testRoot 'classes'
$agentJar = Join-Path $testRoot 'dist\agent.jar'
$testAgent = "-javaagent:$(Join-Path $testRoot 'test-agent.jar')"
$optifine = Join-Path $env:APPDATA 'Badlion Client\Data\OptiFine_1.8.9_HD_U_M5.jar'
$all = "$classes;$cp"
$startup = Get-BedwarsStartupOption $testRoot
# Same entry as the app's "always start Badlion with StatsRadar" setting, in an ordinary Java program.
$autostart = '"-Dbedwarstab.manualActivation=true" "-Dbedwarstab.autostart=true" "-javaagent:' + $agentJar + '=' + $testRoot + '"'
$tests = @(
    @{ Name = 'Worker tests'; Arguments = @('-cp', $all, 'local.bedwarstab.core.WorkerTest', $testRoot) }
    @{ Name = 'Direct game integration test'; Arguments = @($testAgent, '-cp', "$classes;$agentJar;$optifine", 'DirectIntegrationTest', $testRoot) }
    @{ Name = 'In-game alert tests'; Arguments = @('-cp', $all, 'local.bedwarstab.core.AutoWhoAlertTest', $testRoot) }
    @{ Name = 'Instrumentation test'; Arguments = @($testAgent, '-cp', "$classes;$agentJar", 'IntegrationTest', $testRoot) }
    @{ Name = 'Startup agent test'; Options = $startup; Arguments = @('-XX:+DisableAttachMechanism', "-Dbedwarstab.dataDir=$(Join-Path $testRoot 'startup-state')", '-cp', $classes, 'StartupTest', $testRoot) }
    @{ Name = 'Manual app startup test'; Options = $startup; Arguments = @('-XX:+DisableAttachMechanism', '-Dbedwarstab.manualActivation=true', "-Dbedwarstab.dataDir=$(Join-Path $testRoot 'manual-state')", '-cp', "$classes;$agentJar", 'ManualStartupTest', $testRoot) }
    @{ Name = 'Core tests'; Arguments = @('-cp', $all, 'local.bedwarstab.core.CoreTest', "$env:APPDATA\Badlion Client\Data\1.8.9.jar", $testRoot) }
    @{ Name = 'Table rendering tests'; Arguments = @('-cp', $all, 'TableRenderTest', $testRoot) }
    @{ Name = 'Attach diagnostics tests'; Arguments = @('-cp', $all, 'local.bedwarstab.AttachDiagnosticsTest', $testRoot) }
    @{ Name = 'Portable startup tests'; Arguments = @('-cp', $all, 'local.bedwarstab.PortableStartupTest', $testRoot) }
    @{ Name = 'Auto /who state tests'; Arguments = @('-cp', $all, 'local.bedwarstab.core.AutoWhoTest') }
    @{ Name = 'Notes, neighbors and reminder tests'; Arguments = @('-cp', $all, 'local.bedwarstab.core.ExtrasTest', $testRoot) }
    @{ Name = 'Settings concurrency tests'; Arguments = @('-cp', $all, 'local.bedwarstab.SettingsConcurrencyTest', $testRoot) }
    @{ Name = 'Account-wide start option test'; Options = $autostart; Arguments = @("-Dbedwarstab.dataDir=$(Join-Path $testRoot 'autostart-state')", '-cp', $classes, 'AutostartIgnoreTest') }
)
$previousOptions = $env:JAVA_TOOL_OPTIONS
$failed = @(); $running = @(); $number = 0
try {
    foreach ($test in $tests) {
        # At most four at once: several tests measure time and must not wait for a free processor.
        while (@($running | Where-Object { !$_.Process.HasExited }).Count -ge 4) { Start-Sleep -Milliseconds 100 }
        $env:JAVA_TOOL_OPTIONS = $test.Options
        $log = Join-Path $testRoot ('result-' + (++$number))
        $quoted = ($test.Arguments | ForEach-Object { '"' + $_ + '"' }) -join ' '
        $process = Start-Process -FilePath $java -ArgumentList $quoted -NoNewWindow -PassThru -RedirectStandardOutput "$log.out" -RedirectStandardError "$log.err"
        $null = $process.Handle # keeps the exit code readable after the process has ended
        $running += @{ Name = $test.Name; Process = $process; Log = $log }
    }
} finally {
    $env:JAVA_TOOL_OPTIONS = $previousOptions
    foreach ($entry in $running) {
        $entry.Process.WaitForExit()
        Get-Content -LiteralPath "$($entry.Log).out" -Encoding UTF8
        if ($entry.Process.ExitCode -ne 0) { $failed += $entry.Name; Get-Content -LiteralPath "$($entry.Log).err" -Encoding UTF8 }
    }
}
if ($failed.Count) { throw "Failed: $($failed -join ', ')" }
if ($running.Count -ne $tests.Count) { throw 'Not every test was started' }
Write-Output "$($running.Count) test programs passed."
Write-Output 'All tests passed. These tests do not inject into Badlion or use real API keys.'
