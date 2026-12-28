param([ValidateRange(1, 10)][int]$Runs = 3)

$ErrorActionPreference = 'Stop'
$module = $PSScriptRoot
$java = (Get-Command java -CommandType Application).Source
$samples = Get-ChildItem -LiteralPath (Join-Path $module 'samples') -File |
    Where-Object { $_.Extension -in '.txt', '.pdf', '.docx' } |
    Sort-Object Name
$benchmark = Join-Path $module 'target/benchmark'
if (!(Test-Path -LiteralPath (Join-Path $module 'target/dependency'))) {
    throw 'Run mvn package before measuring.'
}
New-Item -ItemType Directory -Path $benchmark -Force | Out-Null

$results = foreach ($sample in $samples) {
    foreach ($run in 1..$Runs) {
        $output = Join-Path $benchmark "$($sample.Name).$run.json"
        $stderr = Join-Path $benchmark "$($sample.Name).$run.stderr"
        $watch = [System.Diagnostics.Stopwatch]::StartNew()
        $start = @{
            FilePath = $java
            WorkingDirectory = $module
            WindowStyle = 'Hidden'
            PassThru = $true
            ArgumentList = @('-Xms16m', '-Xmx128m', '-Djava.awt.headless=true', '-cp',
                'target/classes;target/dependency/*', 'com.zhixu.experiment.Main', "samples/$($sample.Name)")
            RedirectStandardOutput = $output
            RedirectStandardError = $stderr
        }
        $child = Start-Process @start
        try {
            $peak = 0
            do {
                $child.Refresh()
                $peak = [Math]::Max($peak, $child.PeakWorkingSet64)
            } until ($child.WaitForExit(15))
            $watch.Stop()
            if ($child.ExitCode -ne 0 -or $peak -le 0) {
                throw "Measurement failed for $($sample.Name), run $run. See $stderr."
            }
            $json = Get-Content -LiteralPath $output -Raw -Encoding UTF8 | ConvertFrom-Json
            [PSCustomObject]@{
                Sample = $sample.Name
                Run = $run
                Status = $json.status
                Candidates = $json.questions.Count
                Bound = @($json.questions | Where-Object { $null -ne $_.answer }).Count
                Milliseconds = [Math]::Round($watch.Elapsed.TotalMilliseconds, 1)
                PeakWorkingSetBytes = $peak
            }
        } finally {
            $child.Dispose()
        }
    }
}
$results | Export-Csv -LiteralPath (Join-Path $benchmark 'measurements.csv') -NoTypeInformation -Encoding UTF8
$results | Format-Table -AutoSize
