$ErrorActionPreference = 'Stop'
$root = (Resolve-Path 'src\main\java\com\outline').Path
$javaFiles = Get-ChildItem -Path $root -Recurse -File -Filter *.java

Write-Host '=== [1] UNUSED IMPORTS ==='
foreach ($f in $javaFiles) {
  $lines = [IO.File]::ReadAllLines($f.FullName, [Text.Encoding]::UTF8)
  $body = ($lines | Where-Object { $_ -notmatch '^\s*import ' }) -join "`n"
  foreach ($l in $lines) {
    if ($l -match '^\s*import\s+(static\s+)?([\w\.]+);') {
      $simple = ($matches[2] -split '\.')[-1]
      if ($simple -eq '*') { continue }
      if ($body -notmatch ('\b' + [regex]::Escape($simple) + '\b')) { Write-Host ($f.Name + '  ' + $matches[2]) }
    }
  }
}

Write-Host '=== [2] DEBUG MARKERS ==='
foreach ($pat in @('System\.out\.print', 'System\.err\.print', 'printStackTrace', 'TODO', 'FIXME')) {
  foreach ($h in ($javaFiles | Select-String -Pattern $pat -Encoding UTF8)) { Write-Host ($pat + ' -> ' + $h.Path.Substring($root.Length + 1) + ':' + $h.LineNumber) }
}

Write-Host '=== [3] STALE FQN / DEAD SYMBOLS ==='
foreach ($pat in @('render\.pass', 'render\.stage', 'render\.pipeline\.', 'render\.armor', 'render\.item\.', 'render\.gui\.', 'client\.geometry\.OutlineGeometry', '\bShaderPass\b', 'shaderColor', 'SHADER_COLOR', 'ItemOutlineRules', '\bcapture\b.*OutlineDeferred')) {
  foreach ($h in ($javaFiles | Select-String -Pattern $pat -Encoding UTF8)) { Write-Host ($pat + ' -> ' + $h.Path.Substring($root.Length + 1) + ':' + $h.LineNumber + '  ' + $h.Line.Trim()) }
}

Write-Host '=== [4] MIXIN JSON vs DISK ==='
$mx = [IO.File]::ReadAllText('src\main\resources\enchantment_outline.mixins.json', [Text.Encoding]::UTF8) + [IO.File]::ReadAllText('src\main\resources\enchantment_outline_punchy.mixins.json', [Text.Encoding]::UTF8)
foreach ($h in ([regex]::Matches($mx, '"([A-Za-z0-9_\.]*[A-Za-z0-9_]+Mixin)"'))) {
  $name = $h.Groups[1].Value
  $leaf = $name.Substring($name.LastIndexOf('.') + 1)
  $ok = $javaFiles | Where-Object { $_.BaseName -eq $leaf }
  if (-not $ok) { Write-Host ('MISSING CLASS: ' + $name) }
}
Write-Host '=== SCAN DONE ==='
