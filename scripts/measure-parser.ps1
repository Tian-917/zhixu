# Windows, Java 17. Run after packaging the application. Only bundled synthetic samples are used.
$ErrorActionPreference = 'Stop'
Push-Location (Split-Path -Parent $PSScriptRoot)
try {
    foreach ($name in 'standard.pdf', 'mixed-scan.pdf', 'scan.pdf', 'standard.docx', 'formula.docx') {
        $type = [IO.Path]::GetExtension($name).Substring(1).ToUpperInvariant()
        $start = [Diagnostics.ProcessStartInfo]::new('java.exe')
        $start.UseShellExecute = $false
        $start.CreateNoWindow = $true
        $start.RedirectStandardOutput = $true
        $start.RedirectStandardError = $true
        foreach ($arg in '-Xmx80m', '-XX:MaxDirectMemorySize=16m', '-XX:MaxMetaspaceSize=64m',
            '-XX:ReservedCodeCacheSize=32m', '-Xss512k', '-XX:+UseSerialGC', '-XX:ActiveProcessorCount=1',
            '-jar', 'zhixu-server/target/zhixu-server-0.1.0-SNAPSHOT.jar', '--parse-upload',
            $type, "experiments/exam-parser/samples/$name") {
            $start.ArgumentList.Add($arg)
        }
        foreach ($key in @($start.Environment.Keys)) {
            if ($key -notmatch '^(PATH|SYSTEMROOT|TMP|TEMP|LANG)$') { $start.Environment.Remove($key) | Out-Null }
        }
        $clock = [Diagnostics.Stopwatch]::StartNew()
        $child = [Diagnostics.Process]::Start($start)
        try {
            $stdout = $child.StandardOutput.ReadToEndAsync()
            $stderr = $child.StandardError.ReadToEndAsync()
            $peak = 0L
            while (!$child.WaitForExit(10)) {
                if ($clock.Elapsed.TotalSeconds -gt 60) { throw "$name timed out" }
                $child.Refresh()
                try { $peak = [Math]::Max($peak, $child.PeakWorkingSet64) }
                catch { if (!$child.HasExited) { throw } }
            }
            $clock.Stop()
            if ($child.ExitCode -ne 0 -or !$peak) { throw "$name process failed" }
            $result = $stdout.Result | ConvertFrom-Json
            if ($name -eq 'scan.pdf') {
                if ($result.failure -ne 'SCAN_UNSUPPORTED') { throw "$name expected a scan warning" }
            } elseif ($result.failure -or !$result.candidates.Count) { throw "$name missing candidates" }
            [PSCustomObject]@{
                Sample = $name
                Milliseconds = $clock.ElapsedMilliseconds
                PeakWorkingSetMiB = [Math]::Round($peak / 1MB, 2)
                Candidates = $result.candidates.Count
                Failure = $result.failure
            }
        } finally {
            if (!$child.HasExited) { $child.Kill(); $child.WaitForExit() }
            $child.Dispose()
        }
    }
} finally {
    Pop-Location
}
