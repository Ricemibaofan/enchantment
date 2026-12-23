# Compares the deployed Photon pack with the photon_work sources, file by file (ASCII only).
#
# Run it BEFORE repacking and again AFTER. A work-tree file that drifted away from the pack silently
# DOWNDATES the pack when it is deployed (BUGS.md 9.3 - player skin whitening), and a work-tree file that
# is simply NEWER means the last deploy never happened. On a mismatch the changed lines are printed, so a
# comment-only difference can be told apart from one that changes behaviour.
#
# The running game holds the pack open, so this script falls back to shader\photon_v1.4_patched.zip -
# repack_photon.ps1 mirrors that byte copy of the live pack on every deploy, so it stands in for the live
# pack whenever the client is up.
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem

$live = 'C:\A-A Idea\IdeaProjects\A-A minecraft\shaderpacks\photon_v1.4.zip'
$mirror = 'C:\A-A Idea\IdeaProjects\enchantment\shader\photon_v1.4_patched.zip'
$work = 'C:\A-A Idea\IdeaProjects\enchantment\photon_work'

# Same keys as the deploy map in repack_photon.ps1, same source files: photon_work is the only deploy
# source tree. shader\photon_v1.4 is the untouched original pack and must never be a source here either,
# or this check would report IN-SYNC for a file the deploy does not actually read.
$map = [ordered]@{
  'shaders/program/d4_deferred_shading.fsh'      = Join-Path $work 'shaders\program\d4_deferred_shading.fsh'
  'shaders/program/gbuffers_basic.fsh'           = Join-Path $work 'shaders\program\gbuffers_basic.fsh'
  'shaders/program/c4_taa_exposure.fsh'          = Join-Path $work 'shaders\program\c4_taa_exposure.fsh'
  'shaders/program/gbuffers_armor_glint.fsh'     = Join-Path $work 'shaders\program\gbuffers_armor_glint.fsh'
  'shaders/program/c1_blend_layers.fsh'          = Join-Path $work 'deploy\c1_blend_layers.fsh'
  'shaders/program/gbuffers_basic.vsh'           = Join-Path $work 'shaders\program\gbuffers_basic.vsh'
  'shaders/program/gbuffers_all_translucent.vsh' = Join-Path $work 'shaders\program\gbuffers_all_translucent.vsh'
  # Blend lines for the record layers live here, so they are part of the deployed patch surface.
  'shaders/shaders.properties'                 = Join-Path $work 'shaders\shaders.properties'
  'shaders/include/misc/glint_occlusion.glsl'   = Join-Path $work 'shaders\include\misc\glint_occlusion.glsl'
}

function Get-Hash([byte[]]$bytes) {
  $sha = [System.Security.Cryptography.SHA256]::Create()
  try { ($sha.ComputeHash($bytes) | ForEach-Object { $_.ToString('x2') }) -join '' } finally { $sha.Dispose() }
}

function Get-EntryBytes($entry) {
  $es = $entry.Open(); $ms = New-Object System.IO.MemoryStream; $es.CopyTo($ms); $es.Dispose(); $ms.ToArray(); $ms.Dispose()
}

# Prefer the live pack; fall back to the mirror when the game has it open.
$zipPath = $live
try {
  $probe = [System.IO.File]::Open($live, [System.IO.FileMode]::Open, [System.IO.FileAccess]::ReadWrite)
  $probe.Dispose()
} catch {
  $zipPath = $mirror
  Write-Output 'NOTE: live pack is locked by the running game - comparing against the mirror copy instead.'
}

$zip = [System.IO.Compression.ZipFile]::OpenRead($zipPath)
try {
  foreach ($e in $map.GetEnumerator()) {
    $entry = $zip.GetEntry($e.Key)
    if (-not $entry) { Write-Output ('MISSING-IN-ZIP  ' + $e.Key); continue }
    $zipBytes = Get-EntryBytes($entry)
    $fileBytes = [System.IO.File]::ReadAllBytes($e.Value)
    if ((Get-Hash $zipBytes) -eq (Get-Hash $fileBytes)) {
      Write-Output ('IN-SYNC  ' + $e.Key)
      continue
    }
    Write-Output ('DIFFERS  ' + $e.Key)
    $zipText = New-Object System.IO.StreamReader([System.IO.MemoryStream]::New($zipBytes), [System.Text.Encoding]::UTF8)
    $zipLines = @($zipText.ReadToEnd() -split "`r?`n"); $zipText.Dispose()
    $fileText = [System.Text.Encoding]::UTF8.GetString($fileBytes)
    $diff = Compare-Object $zipLines ($fileText -split "`r?`n") -SyncWindow 400
    foreach ($d in $diff) {
      # '<' = only in the pack (a deploy would remove it), '>' = only in the work tree (a deploy would add it).
      Write-Output ('    ' + $d.SideIndicator + ' ' + $d.InputObject)
    }
  }
} finally { $zip.Dispose() }
Write-Output 'VERIFY-DONE'
