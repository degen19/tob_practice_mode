# Two worlds on one set of accounts, for the owner's PC test runner: world 255 keeps the accounts, world 256 reaches them
# through a link of 45 ms each way (the UK and the US), then hop.mjs hops between them. Logs in tools\two-worlds\out.
$tree = (Get-Location).Path
$out = Join-Path $tree 'tools\two-worlds\out'
$two = Join-Path (Split-Path $tree -Parent) "$(Split-Path $tree -Leaf)-world2"
New-Item -ItemType Directory -Force $out | Out-Null
$env:OPENRUNE_LINK_KEY = 'two-worlds-test-key-0123456789abcdef'
cmd /c "gradlew.bat --offline --console=plain :or-cache:mergePluginGamevals :server:app:shadowJar > `"$out\build.log`" 2>&1"
if ($LASTEXITCODE -ne 0) { exit 1 }
$jar = Join-Path $tree 'server\app\build\libs\server.jar'

$worlds = "worlds:`n  - { id: 255, host: `"127.0.0.1`", activity: `"UK`", location: 1 }`n  - { id: 256, host: `"localhost`", activity: `"US`", location: 0 }`n"
$yml = [IO.File]::ReadAllText((Join-Path $tree 'game.yml')) + "`n" + $worlds
[IO.File]::WriteAllText((Join-Path $tree 'game.yml'), $yml)
Remove-Item (Join-Path $tree '.data\postgres') -Recurse -Force -ErrorAction SilentlyContinue
robocopy (Join-Path $tree '.data') (Join-Path $two '.data') /E /XD postgres raw-cache recordings /NFL /NDL /NJH /NJS /NP | Out-Null
$db = 'jdbc:postgresql://127.0.0.1:55442/postgres?connectTimeout=5&socketTimeout=30&tcpKeepAlive=true&reWriteBatchedInserts=true'
$yml2 = $yml -replace '(?m)^game-port: .*', 'game-port: 43794' -replace '(?m)^world: .*', 'world: 256' -replace 'http-port: 8180', 'http-port: 8280' `
    -replace 'same-instance: true', 'same-instance: false' -replace 'link-port: 9191', 'link-port: 9291' `
    -replace '(?m)^    pool-size: .*', "    pool-size: 4`n    jdbc-url: `"$db`"`n    user: `"postgres`"`n    password: `"postgres`""
[IO.File]::WriteAllText((Join-Path $two 'game.yml'), $yml2)
Copy-Item (Join-Path $tree 'game.example.yml') $two -ErrorAction SilentlyContinue

$started = @()
function Start-World($dir, $name) {
    Start-Process cmd -ArgumentList '/c', "java -Xmx3g -Duser.timezone=UTC -jar `"$jar`" > `"$out\$name.log`" 2>&1" -WorkingDirectory $dir -PassThru -WindowStyle Minimized
}
function Wait-World($name, $proc) {
    for ($i = 0; $i -lt 90 -and -not $proc.HasExited; $i++) {
        Start-Sleep 2
        if (Select-String -Path "$out\$name.log" -Pattern 'Server ready in' -Quiet -ErrorAction SilentlyContinue) { return $true }
    }
    return $false
}
$cut = Join-Path $out 'cut'
Remove-Item $cut -ErrorAction SilentlyContinue
try {
    $first = Start-World $tree 'world255'; $started += $first
    if (-not (Wait-World 'world255' $first)) { Add-Content "$out\hop.txt" 'FAIL world 255 did not start'; exit 1 }
    foreach ($args in @(
            @('deploy\uk\LinkForward.java', '55432', '.data\postgres'), @('tools\two-worlds\DelayProxy.java', '55442', '55432', '45', "`"$cut`""),
            @('tools\two-worlds\DelayProxy.java', '9291', '9191', '45', "`"$cut`""),
            @('web\relay\WsRelay.java', 'origins=http://127.0.0.1:8000', 'listen=127.0.0.1:43695', 'game=127.0.0.1:43694'),
            @('web\relay\WsRelay.java', 'origins=http://127.0.0.1:8000', 'listen=127.0.0.1:43795', 'game=127.0.0.1:43794'))) {
        $started += Start-Process java -ArgumentList $args -PassThru -WindowStyle Hidden
    }
    Start-Sleep 6
    $env:OPENRUNE_CENTRAL_HOST = '127.0.0.1'; $env:OPENRUNE_CENTRAL_PORT = '9291'; $env:OPENRUNE_WORLD_KEY = $env:OPENRUNE_LINK_KEY
    $second = Start-World $two 'world256'; $started += $second
    if (-not (Wait-World 'world256' $second)) { Add-Content "$out\hop.txt" 'FAIL world 256 did not start'; exit 1 }
    $node = Join-Path (Split-Path (Split-Path $tree -Parent) -Parent) 'node\node.exe'
    & $node 'tools\two-worlds\hop.mjs' $tree $cut 2>&1 | ForEach-Object { "$_" } | Add-Content "$out\hop.txt"
} finally {
    foreach ($dir in $tree, $two) { New-Item -ItemType File -Force (Join-Path $dir '.data\restart.flag') | Out-Null }
    Start-Sleep 30
    foreach ($p in $started) { if (-not $p.HasExited) { taskkill /T /F /PID $p.Id 2>&1 | Out-Null } }
}
