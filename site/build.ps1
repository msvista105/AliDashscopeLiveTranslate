# ============================================================
#  LiveTranslate docs site builder
#  Reads ../docs/*.md, inlines them into template.html,
#  and writes index.html (fully self-contained, offline-ready).
#
#  Usage: powershell -NoProfile -ExecutionPolicy Bypass -File site\build.ps1
#
#  NOTE: this script is intentionally ASCII-only. Document titles
#  and file names live in docs.json, which is read as UTF-8.
# ============================================================

$ErrorActionPreference = 'Stop'

$siteDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$rootDir = Split-Path -Parent $siteDir
$docsDir = Join-Path $rootDir 'docs'

$template = Join-Path $siteDir 'template.html'
$metaFile = Join-Path $siteDir 'docs.json'
$outFile  = Join-Path $siteDir 'index.html'

if (-not (Test-Path $template)) { throw "Missing template: $template" }
if (-not (Test-Path $metaFile)) { throw "Missing docs.json: $metaFile" }
if (-not (Test-Path $docsDir))  { throw "Missing docs dir: $docsDir" }

$utf8NoBom = New-Object System.Text.UTF8Encoding($false)
$utf8      = New-Object System.Text.UTF8Encoding($true)

$meta = [System.IO.File]::ReadAllText($metaFile, $utf8) | ConvertFrom-Json
$entries = @($meta.docs)

$sb = New-Object System.Text.StringBuilder
$count = 0

foreach ($d in $entries) {
    $path = Join-Path $docsDir $d.file
    if (-not (Test-Path $path)) { throw "Missing document: $path" }

    $md = [System.IO.File]::ReadAllText($path, $utf8)

    if ($md.Contains('</script')) {
        throw "Document contains '</script' and cannot be inlined safely: $($d.file)"
    }

    [void]$sb.AppendLine('<script type="text/markdown" data-id="' + $d.id + '" data-file="' + $d.file + '" data-title="' + $d.title + '">')
    [void]$sb.AppendLine($md)
    [void]$sb.AppendLine('</script>')
    $count++
}

$tpl = [System.IO.File]::ReadAllText($template, $utf8)
if (-not $tpl.Contains('<!--DOCS-->')) { throw "Template is missing the <!--DOCS--> placeholder: $template" }

$html = $tpl.Replace('<!--DOCS-->', $sb.ToString())
[System.IO.File]::WriteAllText($outFile, $html, $utf8NoBom)

$sizeKb = [math]::Round((Get-Item $outFile).Length / 1024, 1)
Write-Host ("Built {0} ({1} KB, {2} documents)" -f $outFile, $sizeKb, $count)