param(
    [Parameter(Mandatory)]
    [string] $MySqlHome,
    [string] $ScratchRoot = [IO.Path]::GetTempPath(),
    [int] $DbPort = 13306,
    [int] $HttpPort = 18080,
    [switch] $Full
)

$ErrorActionPreference = 'Stop'
$repo = Split-Path -Parent $PSScriptRoot
$bin = Join-Path (Resolve-Path -LiteralPath $MySqlHome) 'bin'
$runId = [guid]::NewGuid().ToString('N')
$run = Join-Path $ScratchRoot "zhixu-smoke-$runId"
$data = Join-Path $run 'data'
$initFile = Join-Path $run 'init.sql'
$clientFile = Join-Path $run 'client.cnf'
$mysqlLog = Join-Path $run 'mysql.log'
$mysql = $null
$java = $null

function Assert-ExitCode([string] $operation) {
    if ($LASTEXITCODE -ne 0) {
        throw "$operation failed with exit code $LASTEXITCODE"
    }
}

function Wait-Ready($process, [scriptblock] $probe, [string] $service) {
    $deadline = [DateTime]::UtcNow.AddSeconds(45)
    do {
        if ($process.HasExited) {
            throw "$service exited. See $run"
        }
        if (& $probe) {
            return
        }
        Start-Sleep -Milliseconds 500
    } while ([DateTime]::UtcNow -lt $deadline)
    throw "$service did not become ready. See $run"
}

$rootPassword = [guid]::NewGuid().ToString('N')
$devPassword = [guid]::NewGuid().ToString('N')
$smokePassword = [guid]::NewGuid().ToString('N')
New-Item -ItemType Directory -Path $data -Force | Out-Null
Write-Host "Smoke logs: $run"

Push-Location $repo
try {
    & "$bin/mysqld.exe" --no-defaults --initialize-insecure --console "--datadir=$data"
    Assert-ExitCode 'MySQL initialization'

    @"
ALTER USER 'root'@'localhost' IDENTIFIED BY '$rootPassword';
CREATE DATABASE zhixu CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE DATABASE zhixu_smoke CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE USER 'zhixu'@'127.0.0.1' IDENTIFIED BY '$devPassword';
CREATE USER 'zhixu_smoke'@'127.0.0.1' IDENTIFIED BY '$smokePassword';
GRANT ALL PRIVILEGES ON zhixu.* TO 'zhixu'@'127.0.0.1';
GRANT ALL PRIVILEGES ON zhixu_smoke.* TO 'zhixu_smoke'@'127.0.0.1';
"@ | Set-Content -LiteralPath $initFile -Encoding ascii

    @"
[client]
protocol=TCP
host=127.0.0.1
port=$DbPort
user=root
password=$rootPassword
"@ | Set-Content -LiteralPath $clientFile -Encoding ascii

    $mysql = Start-Process -FilePath "$bin/mysqld.exe" -ArgumentList @(
        '--no-defaults', '--bind-address=127.0.0.1', '--mysqlx=OFF', "--port=$DbPort",
        "--datadir=`"$data`"", "--init-file=`"$initFile`"", "--log-error=`"$mysqlLog`""
    ) -WindowStyle Hidden -PassThru `
        -RedirectStandardError (Join-Path $run 'mysql.err.log')
    Wait-Ready $mysql {
        (Test-Path -LiteralPath $mysqlLog) -and
            (Select-String -Quiet -SimpleMatch 'ready for connections' -LiteralPath $mysqlLog)
    } 'MySQL'
    Remove-Item -LiteralPath $initFile

    & "$bin/mysql.exe" "--defaults-extra-file=$clientFile" --batch --execute="
        SELECT VERSION() AS mysql_version;
        SELECT COUNT(*) AS tables_before_migration FROM information_schema.tables
        WHERE table_schema IN ('zhixu','zhixu_smoke');"
    Assert-ExitCode 'Empty database check'

    $env:ZHIXU_DB_PORT = $DbPort.ToString()
    $env:SPRING_PROFILES_ACTIVE = 'test'
    $env:ZHIXU_SMOKE_DB_PASSWORD = $smokePassword
    if ($Full) {
        & "$PSScriptRoot/check.ps1" -MySql
    } else {
        & .\mvnw.cmd -B -ntp -f zhixu-server/pom.xml -Pmysql-smoke verify
    }
    Assert-ExitCode 'Maven integration test'

    # Keep inherited Spring and JVM settings away from the packaged smoke process.
    $childEnvironment = @{}
    Get-ChildItem Env: | Where-Object Name -Match '^(SPRING_|JAVA_TOOL_OPTIONS$|JDK_JAVA_OPTIONS$|_JAVA_OPTIONS$|ZHIXU_SMOKE_)' |
        ForEach-Object { $childEnvironment[$_.Name] = $null }
    $childEnvironment.SPRING_PROFILES_ACTIVE = 'dev'
    $childEnvironment.SPRING_CONFIG_LOCATION = 'classpath:/'
    $childEnvironment.ZHIXU_HTTP_PORT = $HttpPort.ToString()
    $childEnvironment.ZHIXU_DB_URL = "jdbc:mysql://127.0.0.1:$DbPort/zhixu?sslMode=DISABLED&allowPublicKeyRetrieval=true&connectionTimeZone=UTC"
    $childEnvironment.ZHIXU_DB_USER = 'zhixu'
    $childEnvironment.ZHIXU_DB_PASSWORD = $devPassword
    $java = Start-Process -FilePath 'java.exe' -Environment $childEnvironment -ArgumentList @(
        '-jar', 'zhixu-server/target/zhixu-server-0.1.0-SNAPSHOT.jar'
    ) -WindowStyle Hidden -PassThru -RedirectStandardOutput (Join-Path $run 'server.log') `
        -RedirectStandardError (Join-Path $run 'server.err.log')
    $healthUrl = "http://127.0.0.1:$HttpPort/actuator/health"
    Wait-Ready $java {
        try {
            (Invoke-RestMethod -Uri $healthUrl -TimeoutSec 2).status -eq 'UP'
        } catch {
            $false
        }
    } 'Zhixu'
    $probe = Invoke-RestMethod -Uri $healthUrl -TimeoutSec 3 -ResponseHeadersVariable headers
    if (@($probe.PSObject.Properties).Count -ne 1 -or $probe.status -ne 'UP' -or !$headers['X-Request-Id']) {
        throw 'Expected only status=UP and the X-Request-Id header'
    }
    $probe | ConvertTo-Json -Compress

    & "$bin/mysql.exe" "--defaults-extra-file=$clientFile" --batch --execute="
        SELECT version, success FROM zhixu.flyway_schema_history;
        SELECT version, success FROM zhixu_smoke.flyway_schema_history;
        SELECT COUNT(*) AS rows_after_rollback FROM zhixu_smoke.zhixu_bootstrap_probe;"
    Assert-ExitCode 'Migration history and rollback check'
} finally {
    if ($java -and -not $java.HasExited) {
        Stop-Process -Id $java.Id
    }
    if ($mysql -and -not $mysql.HasExited) {
        & "$bin/mysqladmin.exe" "--defaults-extra-file=$clientFile" shutdown
        if ($LASTEXITCODE -ne 0) {
            Stop-Process -Id $mysql.Id
        }
    }
    Remove-Item -LiteralPath $initFile, $clientFile -ErrorAction SilentlyContinue
    Pop-Location
}
