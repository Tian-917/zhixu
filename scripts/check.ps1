# Run from any directory using PowerShell 7. Database checks require explicit opt-in.
param([switch] $MySql)
$ErrorActionPreference = 'Stop'
$wrapper = if ($IsWindows) { '.\mvnw.cmd' } else { './mvnw' }
$npm = if ($IsWindows) { 'npm.cmd' } else { 'npm' }

function Invoke-Checked([string] $Program, [string[]] $Arguments) {
    & $Program @Arguments
    if ($LASTEXITCODE -ne 0) { throw "$Program failed ($LASTEXITCODE)" }
}

Push-Location (Split-Path -Parent $PSScriptRoot)
$originalOptions = $env:MAVEN_OPTS
try {
    $env:MAVEN_OPTS = "$originalOptions -Dfile.encoding=UTF-8"
    foreach ($project in 'scripts/contract', 'zhixu-miniapp') {
        Invoke-Checked $npm @('--prefix', $project, 'ci', '--ignore-scripts', '--no-audit', '--no-fund')
    }
    Invoke-Checked node @('scripts/contract/validate.mjs')
    Invoke-Checked $npm @('--prefix', 'zhixu-miniapp', 'run', 'build')
    Invoke-Checked $npm @('--prefix', 'zhixu-miniapp', 'test')
    $build = @('-B', '-ntp', '-f', 'zhixu-server/pom.xml', 'clean', 'verify',
        'org.apache.maven.plugins:maven-dependency-plugin:3.9.0:tree', '-DoutputFile=target/dependencies.actual')
    if ($MySql) { $build += @('-Pmysql-smoke', '-Dzhixu.clientIT=true') }
    Invoke-Checked $wrapper $build
    $lock = Get-Content zhixu-server/dependencies.lock
    $actual = Get-Content zhixu-server/target/dependencies.actual
    if (($lock -join "`n") -cne ($actual -join "`n")) { throw 'Review changes to dependencies.lock' }
    Invoke-Checked node @('scripts/check-production.mjs')
    Invoke-Checked $wrapper @('-B', '-ntp', '-f', 'experiments/exam-parser/pom.xml', 'test')
} finally {
    $env:MAVEN_OPTS = $originalOptions
    Pop-Location
}
