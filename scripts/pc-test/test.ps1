# Claude drops a build (the public tree, no bots: what the UK world runs) into .test\trees\<id>.tar and names it in
# .test\request.txt. This builds it next to your server, starts it on port 43694 (yours stays on 43594), runs the
# checks the request names, writes .test\result.txt and shuts the test server down again.
$test = $PSScriptRoot
$server = Split-Path $test -Parent
$trees = Join-Path $test 'trees'
$node = Join-Path $test 'node\node.exe'
$Host.UI.RawUI.WindowTitle = 'ToB test builds (leave open)'
$env:JAVA_HOME = Join-Path (Split-Path $server -Parent) 'jdk21'
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
New-Item -ItemType Directory -Force $trees | Out-Null

function Log($text) {
    $line = "[$(Get-Date -Format HH:mm:ss)] $text"
    Write-Host $line
    Add-Content (Join-Path $test 'status.txt') $line
}

function Get-Node {
    if (Test-Path $node) { return }
    Log 'downloading Node.js for the checks (once)...'
    $zip = Join-Path $test 'node.zip'
    $unpacked = Join-Path $test 'node-unpacked'
    Invoke-WebRequest 'https://nodejs.org/dist/v22.12.0/node-v22.12.0-win-x64.zip' -OutFile $zip
    Expand-Archive $zip $unpacked -Force
    Move-Item (Join-Path $unpacked 'node-v22.12.0-win-x64') (Join-Path $test 'node')
    Remove-Item $zip, $unpacked -Recurse -Force
}

function Stop-Tree($proc) {
    if ($proc -and -not $proc.HasExited) { taskkill /T /F /PID $proc.Id 2>&1 | Out-Null }
}

function Run-Request($request) {
    $id = $request.tree
    $tree = Join-Path $trees $id
    $result = Join-Path $test 'result.txt'
    Set-Content $result "request $id, checks: $($request.checks)"
    Get-ChildItem $trees -Directory | Where-Object Name -ne $id | Remove-Item -Recurse -Force
    Get-ChildItem $trees -Filter *.tgz | Where-Object BaseName -ne $id | Remove-Item -Force
    if (-not (Test-Path $tree)) {
        New-Item -ItemType Directory $tree | Out-Null
        tar -xf (Join-Path $trees "$id.tgz") -C $tree
    }
    Copy-Item (Join-Path $test 'game.yml') $tree -Force
    # your server's cache as the starting point; its incremental state stays behind so nothing stale is reused
    robocopy (Join-Path $server '.data\cache') (Join-Path $tree '.data\cache') /E /XD incremental_live incremental_server /NFL /NDL /NJH /NJS /NP | Out-Null
    Copy-Item (Join-Path $server '.data\gamevals-binary\*.dat') (Join-Path $tree '.data\gamevals-binary') -Force
    Copy-Item (Join-Path $server '.data\*.key') (Join-Path $tree '.data') -Force

    Push-Location $tree
    try {
        Log "${id}: building the cache..."
        cmd /c "gradlew.bat :or-cache:buildCache --console=plain --no-configuration-cache > build.log 2>&1"
        if ($LASTEXITCODE -ne 0) { Log "${id}: FAILED building the cache (trees\$id\build.log)"; Add-Content $result 'FAILED: cache build'; return }

        Log "${id}: compiling and starting the test server..."
        $game = Start-Process cmd -ArgumentList '/c', 'gradlew.bat run --console=plain --no-configuration-cache > server.log 2>&1' -PassThru -WindowStyle Minimized
        $ready = $false
        for ($i = 0; $i -lt 240 -and -not $game.HasExited; $i++) {
            Start-Sleep 5
            if (Select-String -Path server.log -Pattern 'Server ready in' -Quiet -ErrorAction SilentlyContinue) { $ready = $true; break }
        }
        if (-not $ready) { Log "${id}: FAILED starting (trees\$id\server.log)"; Add-Content $result 'FAILED: server start'; Stop-Tree $game; return }

        $relay = Start-Process java -ArgumentList 'web\relay\WsRelay.java', 'origins=http://127.0.0.1:8000', 'listen=127.0.0.1:43695', 'game=127.0.0.1:43694' -PassThru -WindowStyle Hidden
        Start-Sleep 5
        Get-Node
        foreach ($check in ($request.checks -split '\s+' | Where-Object { $_ })) {
            Log "${id}: check $check"
            Add-Content $result "== $check"
            & $node (Join-Path $test "checks\$check.mjs") $tree 2>&1 | ForEach-Object { "$_" } | Add-Content $result
        }

        Log "${id}: stopping the test server..."
        New-Item -ItemType File -Force '.data\restart.flag' | Out-Null
        for ($i = 0; $i -lt 24 -and -not $game.HasExited; $i++) { Start-Sleep 5 }
        Stop-Tree $game
        Stop-Tree $relay
        Add-Content $result 'done'
        Log "${id}: done"
    } finally {
        Pop-Location
    }
}

Log 'waiting for test builds (close this window to stop)'
while ($true) {
    $file = Join-Path $test 'request.txt'
    if (-not (Test-Path $file)) { Start-Sleep 5; continue }
    $request = @{}
    Get-Content $file | ForEach-Object { if ($_ -match '^(\w+)=(.*)$') { $request[$matches[1]] = $matches[2].Trim() } }
    Remove-Item $file
    Remove-Item (Join-Path $test 'status.txt') -ErrorAction SilentlyContinue
    try { Run-Request $request } catch { Log "error: $_"; Add-Content (Join-Path $test 'result.txt') "FAILED: $_" }
}
