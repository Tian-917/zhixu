param(
    [Parameter(Mandatory)]
    [string] $MySqlHome,
    [string] $ScratchRoot = [IO.Path]::GetTempPath(),
    [int] $DbPort = 13306,
    [int] $HttpPort = 18080,
    [switch] $ParserRestart,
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
    if ($ParserRestart) { $childEnvironment.ZHIXU_FILES_ROOT = Join-Path $run 'private' }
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

    if ($ParserRestart) {
        # Seed only the isolated database initialized above, then kill this smoke server mid-claim.
        function Invoke-ParserProbe([string] $sql) {
            $result = & "$bin/mysql.exe" "--defaults-extra-file=$clientFile" --batch --skip-column-names --database=zhixu --execute=$sql
            Assert-ExitCode 'Parser smoke SQL'
            return $result
        }
        $key = [guid]::NewGuid().ToString()
        $sample = Get-Item -LiteralPath 'experiments/exam-parser/samples/standard.docx'
        Copy-Item -LiteralPath $sample.FullName -Destination (Join-Path $childEnvironment.ZHIXU_FILES_ROOT $key)
        Invoke-ParserProbe "
            SET time_zone='+00:00';
            INSERT INTO app_user(appid,openid) VALUES('restart','synthetic');
            INSERT INTO semester(user_id,name,first_monday,total_weeks) VALUES(1,'test','2027-03-01',18);
            INSERT INTO course(user_id,semester_id,name) VALUES(1,1,'math');
            INSERT INTO stored_file(user_id,object_key,original_name,media_type,size_bytes,status,expires_at)
                VALUES(1,'$key','standard.docx','DOCX',$($sample.Length),'READY',UTC_TIMESTAMP()+INTERVAL 1 DAY);
            INSERT INTO parse_job(user_id,course_id,file_id) VALUES(1,1,1);"
        $state = "SELECT CONCAT(status,'/',attempt) FROM parse_job WHERE id=1"
        $until = [DateTime]::UtcNow.AddSeconds(15)
        while ((Invoke-ParserProbe $state) -ne 'RUNNING/1') {
            if ([DateTime]::UtcNow -gt $until) { throw 'Initial claim not observed' }
            Start-Sleep -Milliseconds 50
        }
        $java.Kill()
        $java.WaitForExit()
        Write-Host 'Stopped packaged server during RUNNING/1. Waiting for real lease expiry.'
        $java = Start-Process -FilePath 'java.exe' -Environment $childEnvironment -ArgumentList @(
            '-Xmx384m', '-jar', 'zhixu-server/target/zhixu-server-0.1.0-SNAPSHOT.jar'
        ) -WindowStyle Hidden -PassThru -RedirectStandardOutput (Join-Path $run 'restart.log') `
            -RedirectStandardError (Join-Path $run 'restart.err.log')
        $until = [DateTime]::UtcNow.AddSeconds(115)
        do {
            if ($java.HasExited -or [DateTime]::UtcNow -gt $until) { throw "Recovery failed. See $run" }
            Start-Sleep -Seconds 1
            $current = Invoke-ParserProbe $state
        } until ($current -eq 'REVIEW/2')
        $drafts = Invoke-ParserProbe "SELECT COUNT(*) FROM import_draft WHERE parse_job_id=1 AND JSON_LENGTH(candidates)=2"
        if ($drafts -ne 1) { throw 'Expected a single recovered two-question draft' }
        $java.Refresh()
        Write-Host "Restart $current, drafts=$drafts, server peak working set MiB=$([Math]::Round($java.PeakWorkingSet64 / 1MB, 2))"
    }
    if ($Full) {
        # Exercise the packaged offline replay against the disposable schema, never a configured database.
        Stop-Process -Id $java.Id
        $java.WaitForExit()
        $ledger = Join-Path $run 'ledger.tsv'
        & "$bin/mysql.exe" "--defaults-extra-file=$clientFile" --database=zhixu --execute="
            INSERT INTO app_user(id,appid,openid) VALUES(9000001,'test','restore');
            INSERT INTO semester(user_id,name,first_monday,total_weeks) VALUES(9000001,'test','2027-03-01',18);"
        Assert-ExitCode 'Replay fixture'
        @('9000001','ACCOUNT','0',[guid]::NewGuid().ToString(),('a' * 64),'2027-01-01 00:00:00','2027-01-31 00:00:00') -join "`t" |
            Set-Content -LiteralPath $ledger -Encoding ascii
        $offline = Start-Process -FilePath 'java.exe' -Environment $childEnvironment -ArgumentList @(
            '-jar', 'zhixu-server/target/zhixu-server-0.1.0-SNAPSHOT.jar', '--replay-deletions', "`"$ledger`"", '1'
        ) -WindowStyle Hidden -PassThru -RedirectStandardOutput (Join-Path $run 'offline.log') `
            -RedirectStandardError (Join-Path $run 'offline.err.log')
        if (!$offline.WaitForExit(45000)) {
            Stop-Process -Id $offline.Id
            throw 'Offline replay timed out'
        }
        if ($offline.ExitCode -ne 0) { throw "Offline replay failed. See $run" }
        $closed = & "$bin/mysql.exe" "--defaults-extra-file=$clientFile" --database=zhixu --batch --skip-column-names --execute="
            SELECT COUNT(*) FROM app_user WHERE id=9000001 AND status='CLOSED'
                AND NOT EXISTS (SELECT 1 FROM semester WHERE user_id=9000001);"
        Assert-ExitCode 'Replay state'
        if ($closed -ne 1) { throw 'Restored account not closed' }
        Write-Host 'Offline deletion replay verified'
    }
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
