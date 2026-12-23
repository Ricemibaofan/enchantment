$ErrorActionPreference = "Stop"
$root = $PSScriptRoot
$src  = Join-Path $root "src\main"
$data = Join-Path $root "code_doc_data.json"
$out  = Join-Path $root "EnchantmentOutline_SourceCode.md"

$utf8 = New-Object System.Text.UTF8Encoding($false)
$json = [System.IO.File]::ReadAllText($data, [System.Text.Encoding]::UTF8)
$cfg  = $json | ConvertFrom-Json

function Get-Lang($rel) {
  if ($rel -like "*.java") { return "java" }
  if ($rel -like "*.json") { return "json" }
  return "glsl"
}

$sb = New-Object System.Text.StringBuilder
$null = $sb.AppendLine($cfg.title)
$null = $sb.AppendLine("")
$null = $sb.AppendLine($cfg.note1)
$null = $sb.AppendLine($cfg.note2)
$null = $sb.AppendLine("")
$null = $sb.AppendLine($cfg.overviewHeading)
$null = $sb.AppendLine("")
foreach ($line in $cfg.overview) { $null = $sb.AppendLine($line) }
$null = $sb.AppendLine("")
$null = $sb.AppendLine($cfg.filelistHeading)
$null = $sb.AppendLine("")

foreach ($rel in $cfg.order) {
  $abs = Join-Path $src $rel
  $display = "src/main/" + ($rel -replace "\\", "/")
  if (-not (Test-Path $abs)) {
    $null = $sb.AppendLine("### " + $cfg.missingLabel + ": " + $display)
    $null = $sb.AppendLine("")
    continue
  }
  $lang = Get-Lang $rel
  $content = [System.IO.File]::ReadAllText($abs, [System.Text.Encoding]::UTF8)
  $role = $cfg.desc.$rel
  $null = $sb.AppendLine("### " + $display)
  $null = $sb.AppendLine("")
  $null = $sb.AppendLine("**" + $cfg.roleLabel + "**: " + $role)
  $null = $sb.AppendLine("")
  $null = $sb.AppendLine('````' + $lang)
  $null = $sb.AppendLine($content.TrimEnd())
  $null = $sb.AppendLine('````')
  $null = $sb.AppendLine("")
}

[System.IO.File]::WriteAllText($out, $sb.ToString(), $utf8)
$lineCount = ([System.IO.File]::ReadAllLines($out)).Count
Write-Output ("Generated: " + $out)
Write-Output ("Lines: " + $lineCount)
Write-Output ("Files: " + $cfg.order.Count)
