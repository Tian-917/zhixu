param([string] $DevTools = 'D:/微信web开发者工具')
$ErrorActionPreference = 'Stop'
$compiler = Join-Path $DevTools 'resources/app.asar.unpacked/node_modules/wcc-exec'
$output = Join-Path $PSScriptRoot '../../.local/mini-compiler'
[void][IO.Directory]::CreateDirectory($output)
Push-Location (Join-Path $PSScriptRoot '../dist')
try {
    $templates = @(Get-ChildItem -File -Recurse -Include '*.wxml','*.wxs' | ForEach-Object {
        [IO.Path]::GetRelativePath((Get-Location).Path, $_.FullName).Replace('\','/')
    })
    $styles = @(Get-ChildItem -File -Recurse -Filter '*.wxss' | ForEach-Object {
        [IO.Path]::GetRelativePath((Get-Location).Path, $_.FullName).Replace('\','/')
    })
    & (Join-Path $compiler 'wcc.exe') -o (Join-Path $output 'templates.js') @templates
    if ($LASTEXITCODE) { throw 'WXML compilation failed' }
    & (Join-Path $compiler 'wcsc.exe') -lc -pc $styles.Count -o (Join-Path $output 'styles.js') @styles
    if ($LASTEXITCODE) { throw 'WXSS compilation failed' }
    "Compiled $($templates.Count) WXML/WXS and $($styles.Count) WXSS files."
} finally {
    Pop-Location
}
