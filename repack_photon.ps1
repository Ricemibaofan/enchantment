# Repack Photon work files into the shaderpack zip used by the game (ASCII only:
# PowerShell 5.1 decodes BOM-less files as ANSI, and Chinese comments can swallow the next line).
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem

$zipPath = 'C:\A-A Idea\IdeaProjects\A-A minecraft\shaderpacks\photon_v1.4.zip'
$work = 'C:\A-A Idea\IdeaProjects\enchantment\photon_work'

# Reject a pack the running client still holds open before doing anything else. ZipArchive opens its
# file exclusively in Update mode, so there is no way to read (let alone back up) the pack while the
# handle is live: probing with an exclusive open here is both the lock check and the guarantee that the
# backup below copies the real pre-change pack.
try {
  $probe = [System.IO.File]::Open($zipPath, [System.IO.FileMode]::Open, [System.IO.FileAccess]::ReadWrite)
  $probe.Dispose()
} catch {
  Write-Output 'LOCKED: the game still has this shader pack open - close the client and repack again. Nothing was changed.'
  exit 1
}

# Backup the current zip with a timestamp before touching it.
$stamp = Get-Date -Format 'yyyyMMdd_HHmmss'
Copy-Item -LiteralPath $zipPath (Join-Path (Split-Path $zipPath) ("photon_v1.4_backup_$stamp.zip")) -Force

# Keep only the 3 newest backups so repeated repacks do not pile up in shaderpacks.
Get-ChildItem (Split-Path $zipPath) -Filter 'photon_v1.4_backup_*.zip' |
  Sort-Object LastWriteTime -Descending | Select-Object -Skip 3 | Remove-Item -Force

# Only files listed here are deployed. The whole photon_work tree below was re-bases 1:1 from the LIVE
# deployed pack (shader\photon_v1.4_patched.zip, hash-identical to the instance zip) on 2026-11-04, after
# the stale pre-deletion tree was wiped. Never copy a file into this tree from any other Photon generation:
# deploying a not-re-based copy silently downgrades the pack (see BUGS.md 9.3, player skin whitening).
# To change another file: extract it from the live zip into photon_work first, then add it back here.
# verify_photon.ps1 diffs this tree against the pack and is the check that catches such drift.
$map = [ordered]@{
  'shaders/program/d4_deferred_shading.fsh'  = Join-Path $work 'shaders\program\d4_deferred_shading.fsh'
  # [Enchantment Outline] gbuffers_basic writes a reserved material id (200/255) on the outline shell so
  # d4 can recognize the shell even where it lies over a solid surface (the local player). world0/world-1/
  # world1 gbuffers_basic are just wrappers that #include this body, so only this file needs deploying.
  'shaders/program/gbuffers_basic.fsh'       = Join-Path $work 'shaders\program\gbuffers_basic.fsh'
  # [Enchantment Outline] c4 TAA protects the 1px outline (forced alpha=1, no history) so it stops
  # dissolving where it overlaps the moving local player. photon_work c4 is verified same-generation as
  # the live pack (both 396 lines, identical body), so deploying it is safe (unlike the other stale tree).
  'shaders/program/c4_taa_exposure.fsh'      = Join-Path $work 'shaders\program\c4_taa_exposure.fsh'
  # [Enchantment Outline] c1_blend_layers drops the translucent-layer contribution on pixels whose
  # gbuffer material id is the outline shell (200 +/- tolerance), so a translucent overlay (local
  # player skin layer / armor glint) can no longer paint over the ring in the composite step.
  # [Enchantment Outline] armor glint record layer: writes the glint into colortex16 (hand pass
  # filtered out via hand_depth) so c1 can re-apply it with a depth recheck. Re-based from the live pack.
  'shaders/program/gbuffers_armor_glint.fsh' = Join-Path $work 'shaders\program\gbuffers_armor_glint.fsh'
  # MUST come from photon_work/deploy (re-based copy of the live 573-line version): older c1 copies in
  # circulation are a DIFFERENT Photon generation (675 lines) and deploying them would downgrade the pack.
  'shaders/program/c1_blend_layers.fsh'      = Join-Path $work 'deploy\c1_blend_layers.fsh'
  # [Enchantment Outline] TAA sub-pixel jitter exemption for the outline stack: gbuffers_basic draws
  # the ring, gbuffers_all_translucent draws items (ProgramId Item -> TexturedLit -> Textured). Both
  # copies were extracted from the live zip and compared by fc /b (no differences) before patching, and
  # they are kept in photon_work like every other deployed file - shader\photon_v1.4 is the untouched
  # original pack and must not be a deploy source, or an edit made there would silently never reach the
  # pack.
  'shaders/program/gbuffers_basic.vsh'        = Join-Path $work 'shaders\program\gbuffers_basic.vsh'
  'shaders/program/gbuffers_all_translucent.vsh' = Join-Path $work 'shaders\program\gbuffers_all_translucent.vsh'
  # [Enchantment Outline] ENTITIES_CUTOUT pipeline maps to gbuffers_all_solid: armor outline shells are
  # submitted with block+sky light both pinned to 240 (FULLBRIGHT_LIGHT), and the ENTITIES vertex block
  # rewrites material_mask to 200 on that signature so d4 rebuilds the shell as emissive instead of letting
  # it fall back into ordinary deferred lighting (armor bottom edge vanishing with shaders on).
  'shaders/program/gbuffers_all_solid.vsh'    = Join-Path $work 'shaders\program\gbuffers_all_solid.vsh'
  # [Enchantment Outline] shaders.properties carries the per-buffer blend lines the record layers need
  # (colortex13 additive for the translucent layer, colortex16 replace for the armor glint record). Those
  # lines were patched into the live pack by hand and were NOT tracked by this deploy list, so a rebuild of
  # the pack from any other copy silently lost them. The work copy was extracted from the live pack on
  # 2026-11-05, so deploying it is a no-op today and only makes the lines reproducible from now on.
  'shaders/shaders.properties'                = Join-Path $work 'shaders\shaders.properties'
  # [Enchantment Outline] depth-recheck helper for the armor glint record layer (colortex16), included by
  # c1_blend_layers. It exists only in the patched pack and had no tracked source either, so a rebuild
  # would have left c1 including a missing file and Iris disabling the pipeline.
  'shaders/include/misc/glint_occlusion.glsl'  = Join-Path $work 'shaders\include\misc\glint_occlusion.glsl'
  # settings.glsl must never be repacked from photon_work: the pack still carries shader files that are
  # not in this list and reference defines this tree has already dropped, so deploying a work settings.glsl
  # breaks the pipeline with "undefined variable ..." and Iris disables shaders entirely. Put new constants
  # in the consuming shader behind an #ifndef guard instead.
}

$zip = [System.IO.Compression.ZipFile]::Open($zipPath, [System.IO.Compression.ZipArchiveMode]::Update)

try {
  # gbuffers_glint is not a program name in Iris (only ArmorGlint exists), so these
  # wrappers added earlier are dead entries and must not stay in the pack.
  foreach ($k in @(
    'shaders/program/gbuffers_glint.fsh',
    'shaders/program/gbuffers_glint.vsh',
    'shaders/world0/gbuffers_glint.fsh',
    'shaders/world0/gbuffers_glint.vsh',
    'shaders/world1/gbuffers_glint.fsh',
    'shaders/world1/gbuffers_glint.vsh',
    'shaders/world-1/gbuffers_glint.fsh',
    'shaders/world-1/gbuffers_glint.vsh'
  )) {
    $old = $zip.GetEntry($k)
    if ($old) { $old.Delete(); Write-Output ("REMOVED: " + $k) }
  }

  foreach ($e in $map.GetEnumerator()) {
    $old = $zip.GetEntry($e.Key)
    if ($old) { $old.Delete() }
    $entry = $zip.CreateEntry($e.Key)
    $src = [System.IO.File]::OpenRead($e.Value)
    $dst = $entry.Open()
    $src.CopyTo($dst)
    $dst.Dispose(); $src.Dispose()
    Write-Output ("UPDATED: " + $e.Key)
  }
} finally {
  $zip.Dispose()
}

# Mirror the fresh zip into the project shader folder so both copies stay identical.
$mirror = 'C:\A-A Idea\IdeaProjects\enchantment\shader\photon_v1.4_patched.zip'
Copy-Item -LiteralPath $zipPath -Destination $mirror -Force
Write-Output ("MIRRORED: " + (Get-Item -LiteralPath $mirror).Length)

Write-Output 'REPACKAGE-DONE'