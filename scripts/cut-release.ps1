<#
.SYNOPSIS
    Cuts a GraphCompose release: bumps pom versions, updates the
    showcase site links, regenerates the examples manifest, runs
    verify, commits, tags, pushes — then flips the showcase links
    back to the release branch so ongoing dev work stays linkable.

.DESCRIPTION
    Modes:

      Default          — full release cut. Requires the release branch
                         (-Branch, default develop) clean and in sync
                         with origin. Performs all 10 steps end to end
                         with prompts before each remote action (push
                         the branch, push tag, merge to main).

      -DryRun          — print every step without executing it. Use
                         to preview what the release will do.

      -SkipPush        — perform local changes (bump, tag, commit)
                         but do NOT push. Useful for staging a
                         release locally before publishing.

      -PostReleaseOnly — skip the release work entirely; open the next
                         development line. Bumps every train pom to the next
                         patch -SNAPSHOT (leaving the README/showcase install
                         snippets on the just-published release), runs
                         `mvnw validate` + VersionConsistencyGuardTest to
                         validate the bump, flips ShowcaseMetadata.GH_BASE back
                         to /blob/<branch>, re-runs ShowcaseSync, then commits +
                         pushes. Runs the same branch / clean-tree / origin-sync
                         preflight as a real cut. Idempotent: skips the bump when
                         the poms are already a -SNAPSHOT.

      -SkipVerify      — skip the mvnw verify gate. Only use when
                         you've just run verify yourself and don't
                         want to wait another minute.

      -SkipShowcase    — skip the showcase steps (GH_BASE flip +
                         ShowcaseSync regen) and leave the showcase
                         out of the release commit. Use for a pure
                         code release where no example render changed,
                         so you don't need fresh generated PDFs. The
                         version bump still updates web/index.html.

.EXAMPLE
    pwsh ./scripts/cut-release.ps1 -Version 1.6.0
    # full release of v1.6.0

.EXAMPLE
    pwsh ./scripts/cut-release.ps1 -Version 1.6.0 -DryRun
    # preview what would happen

.EXAMPLE
    pwsh ./scripts/cut-release.ps1 -Version 2.0.0-rc.1 -Branch 2.0-dev -DryRun
    # preview the 2.0 release-candidate cut from 2.0-dev

.EXAMPLE
    pwsh ./scripts/cut-release.ps1 -PostReleaseOnly -Branch 2.0-dev
    # post-release: flip showcase links back to /blob/2.0-dev

.NOTES
    Author: Artem Demchyshyn
    Pre-conditions:
      - on the release branch (-Branch, default develop)
      - working tree clean
      - the release branch in sync with its origin
      - tag v$Version doesn't already exist

    Post-release reminder: after pushing the tag, merge the release
    branch into main so GitHub Pages picks up the new docs, then run
    this script with -PostReleaseOnly -Branch <branch> to open the next
    -SNAPSHOT development line and flip the showcase links back.
#>

[CmdletBinding(DefaultParameterSetName='Release')]
param(
    # The release branch to cut from / push to. Defaults to `develop` (the 1.9.x
    # line); pass `-Branch 2.0-dev` to cut the 2.0 line. Common to both modes.
    [string]$Branch = 'develop',

    [Parameter(Mandatory=$true, ParameterSetName='Release')]
    [string]$Version,

    # Common to both modes so -PostReleaseOnly can also be previewed.
    [switch]$DryRun,

    [Parameter(ParameterSetName='Release')]
    [switch]$SkipPush,

    [Parameter(ParameterSetName='Release')]
    [switch]$SkipVerify,

    [Parameter(ParameterSetName='Release')]
    [switch]$SkipShowcase,

    [Parameter(Mandatory=$true, ParameterSetName='PostRelease')]
    [switch]$PostReleaseOnly
)

$ErrorActionPreference = 'Stop'
$repoRoot = (Resolve-Path "$PSScriptRoot/..").Path
$showcaseMetadata = Join-Path $repoRoot 'examples/src/main/java/com/demcha/examples/support/ShowcaseMetadata.java'
$mvnw = Join-Path $repoRoot 'mvnw.cmd'

function Step($n, $title) {
    Write-Host ""
    Write-Host "[$n] $title" -ForegroundColor Cyan
}

function Note($message) {
    Write-Host "    $message" -ForegroundColor DarkGray
}

function Run($command) {
    if ($DryRun) {
        Write-Host "    [DRY RUN] $command" -ForegroundColor Yellow
    } else {
        Write-Host "    > $command" -ForegroundColor DarkGray
        Invoke-Expression $command
        if ($LASTEXITCODE -ne 0) {
            throw "Command failed (exit $LASTEXITCODE): $command"
        }
    }
}

function Invoke-Git {
    # Every git call that changes the repository — fetch, add, commit, tag, push,
    # checkout — goes through here. PowerShell does not stop on a native command's non-zero exit, so a
    # bare `git commit` that loses to a stale .git/index.lock prints "fatal:" and the
    # script carries on. On the 2.4.0 cut that is what happened: the add and the commit
    # both failed, the script reported "commit: Release v2.4.0", and Step 7 tagged the
    # commit before it. Throwing here stops the release at the step that failed, before
    # a tag can name the wrong commit or a push can publish it.
    #
    # Automatic gc and maintenance are switched off for these calls. A commit or a fetch
    # may start `git maintenance run --auto`, and on Windows a repack that cannot delete
    # an object directory held open by another git process (another worktree's) asks
    # "Should I try again? (y/n)" for each one. On the 2.5.0 cut that prompt stopped the
    # script after the release commit, and the tag and push were done by hand.
    #
    # A pathspec separator must be passed quoted, as '--'. PowerShell reads a bare -- in a
    # call to any of its own functions as the end of the function's parameters and drops
    # it, so `Invoke-Git checkout -- web/showcase` runs `git checkout web/showcase` — which
    # switches to a branch or tag of that name instead of restoring the paths, once one
    # exists. Nothing in here can put it back: it is gone before $args is filled. A quoted
    # '--' or one inside a splatted array arrives intact.
    git -c gc.auto=0 -c maintenance.auto=false @args
    if ($LASTEXITCODE -ne 0) {
        throw "git $($args -join ' ') failed (exit $LASTEXITCODE); nothing after it ran."
    }
}

function Assert-BranchPreflight($branch) {
    # Shared safety gate for BOTH a full release cut and -PostReleaseOnly: the current
    # branch is the target branch, the working tree is clean, and the local branch is
    # in sync with origin. In -DryRun the gate is relaxed so the flow can be previewed
    # from any branch (e.g. while iterating on this script); live runs fail loudly.
    $currentBranch = (git rev-parse --abbrev-ref HEAD).Trim()
    if ($DryRun) {
        Note "branch: $currentBranch (gate relaxed for -DryRun)"
        return
    }

    # 1. On the target branch?
    if ($currentBranch -ne $branch) {
        throw "Not on $branch branch (currently on $currentBranch). Switch to $branch first."
    }
    Note "branch: $branch OK"

    # 2. Working tree clean? `git status --porcelain` reports STAGED (column 1),
    #    unstaged (column 2), and untracked entries — any output means not clean.
    if (git status --porcelain) {
        throw "Working tree has uncommitted or staged changes. Commit or stash first."
    }
    Note "working tree: clean (incl. staged) OK"

    # 3. Local branch in sync with origin? A silently-failed fetch (network / auth)
    #    would compare against a STALE origin ref and wrongly report "in sync", so
    #    check every git exit code before trusting the comparison. The fetch goes
    #    through Invoke-Git, which throws on a failed fetch and keeps auto-gc off.
    Invoke-Git fetch origin $branch --quiet
    # Capture, THEN check the exit code, THEN .Trim(): calling .Trim() on a failed
    # rev-parse's $null output would throw a confusing null-method error and skip the
    # message below.
    $local = git rev-parse $branch
    if ($LASTEXITCODE -ne 0) {
        throw "Failed to resolve local $branch (git rev-parse)."
    }
    $remote = git rev-parse "origin/$branch"
    if ($LASTEXITCODE -ne 0) {
        throw "Failed to resolve origin/$branch (git rev-parse)."
    }
    if ($local.Trim() -ne $remote.Trim()) {
        throw "Local $branch ($local) is not in sync with origin/$branch ($remote). Pull/push first."
    }
    Note "in sync with origin/$branch OK"
}

function Update-PomVersion($pomPath, $newVersion) {
    if (-not (Test-Path $pomPath)) {
        Note "skip (no file): $pomPath"
        return
    }
    $content = Get-Content $pomPath -Raw
    $changed = $false

    # 1. The FIRST <version> in the file. For the library root and the
    #    aggregator this is the project's own <version>; for the reactor
    #    children (examples/, benchmarks/) it is the inherited <parent>
    #    <version>, which must track the aggregator. Either way it sits
    #    before any dependency entries, so a single-shot replace is safe.
    $projectRegex = [regex]'<version>[\w\.\-]+</version>'
    $projectNew = "<version>$newVersion</version>"
    $afterProject = $projectRegex.Replace($content, $projectNew, 1)
    if ($content -ne $afterProject) {
        $content = $afterProject
        $changed = $true
        Note "bumped <version>: $pomPath -> $projectNew"
    }

    # 2. <graphcompose.version> property (if present). Subordinate POMs
    #    (examples/, benchmarks/) declare this property and depend on
    #    "io.github.demchaav:graphcompose:${graphcompose.version}". The
    #    property must track the project version so the published tag
    #    actually resolves on a fresh CI agent without a populated
    #    local m2. Bug surfaced in v1.6.0 release CI: the property
    #    stayed at 1.6.0-beta.1 while the project version flipped to
    #    1.6.0 and CI failed at "Could not find artifact ...:1.6.0-beta.1".
    $propertyRegex = [regex]'<graphcompose\.version>[\w\.\-]+</graphcompose\.version>'
    $propertyNew = "<graphcompose.version>$newVersion</graphcompose.version>"
    $afterProperty = $propertyRegex.Replace($content, $propertyNew, 1)
    if ($content -ne $afterProperty) {
        $content = $afterProperty
        $changed = $true
        Note "bumped <graphcompose.version>: $pomPath -> $propertyNew"
    }

    if (-not $changed) {
        Note "no change: $pomPath (version already $newVersion?)"
        return
    }

    if ($DryRun) {
        Write-Host "    [DRY RUN] Bump $pomPath -> $newVersion" -ForegroundColor Yellow
    } else {
        [System.IO.File]::WriteAllText($pomPath, $content)
    }
}

function Update-JapicmpPreviousBaseline($pomPath, $releasedVersion) {
    # Moves the japicmp.baseline.previous property onto the release just published
    # (why the gate needs it: docs/api-stability.md, Binary-compatibility
    # enforcement). Runs in -PostReleaseOnly, next to the SNAPSHOT bump: on the
    # release commit itself the just-cut version is not on Central yet, so the pin
    # stays one release back until the publish workflow has uploaded it. Idempotent,
    # and held to the CHANGELOG by VersionConsistencyGuardTest. A pom without the
    # property (the render-docx pom, which gates against its floor alone) is left
    # untouched.
    if (-not (Test-Path $pomPath)) {
        Note "skip (no file): $pomPath"
        return $false
    }
    $content = [System.IO.File]::ReadAllText($pomPath)
    $previousRegex = [regex]'<japicmp\.baseline\.previous>[\w\.\-]+</japicmp\.baseline\.previous>'
    $match = $previousRegex.Match($content)
    if (-not $match.Success) {
        Note "no japicmp.baseline.previous property in $pomPath, nothing to move"
        return $false
    }
    $new = '<japicmp.baseline.previous>' + $releasedVersion + '</japicmp.baseline.previous>'
    if ($match.Value -eq $new) {
        Note "japicmp previous baseline already $releasedVersion in $pomPath"
        return $false
    }
    if ($DryRun) {
        Write-Host "    [DRY RUN] japicmp previous baseline: $pomPath to $releasedVersion" -ForegroundColor Yellow
        return $true
    }
    [System.IO.File]::WriteAllText($pomPath, $previousRegex.Replace($content, $new, 1))
    Note "japicmp previous baseline: $pomPath now $releasedVersion"
    return $true
}

function Update-JapicmpMajorBaseline($pomPath, $releasedVersion) {
    # The release that OPENS a major (X.0.0) is the first artifact the new major can
    # be diffed against, so it becomes the floor and the gate goes back to breaking
    # the build. Until it shipped, both pins named the previous major and
    # japicmp.break.binary was false (docs/api-stability.md, Opening a major). Only an
    # X.0.0 release moves them, and only a pom that carries the properties.
    if ($releasedVersion -notmatch '^\d+\.0\.0$') {
        return $false
    }
    if (-not (Test-Path $pomPath)) {
        Note "skip (no file): $pomPath"
        return $false
    }
    $content = [System.IO.File]::ReadAllText($pomPath)
    $floorRegex = [regex]'<japicmp\.baseline\.floor>[\w\.\-]+</japicmp\.baseline\.floor>'
    $breakRegex = [regex]'<japicmp\.break\.binary>[\w]+</japicmp\.break\.binary>'
    if (-not $floorRegex.IsMatch($content)) {
        return $false
    }
    $updated = $floorRegex.Replace($content, '<japicmp.baseline.floor>' + $releasedVersion + '</japicmp.baseline.floor>', 1)
    $updated = $breakRegex.Replace($updated, '<japicmp.break.binary>true</japicmp.break.binary>', 1)
    if ($updated -eq $content) {
        Note "japicmp floor already $releasedVersion in $pomPath"
        return $false
    }
    if ($DryRun) {
        Write-Host "    [DRY RUN] japicmp floor: $pomPath to $releasedVersion, break.binary to true" -ForegroundColor Yellow
        return $true
    }
    [System.IO.File]::WriteAllText($pomPath, $updated)
    Note "japicmp floor: $pomPath now $releasedVersion, break.binary true"
    return $true
}

function Update-AssetVersion($pomPath, $newVersion) {
    # Moves <graphcompose.examples.assetVersion> — the version the committed previews
    # under assets/readme were rendered at. CommittedAssetDriftTest renders at it to
    # compare like with like, and ExampleVersion accepts a released X.Y.Z and nothing
    # else, so this is deliberately NOT part of Update-PomVersion:
    #
    #   * -PostReleaseOnly bumps the train to X.Y.(Z+1)-SNAPSHOT. Carrying the property
    #     along would hand surefire a -SNAPSHOT display version, and the examples module
    #     would throw before comparing a single preview.
    #   * a pre-release cut sets X.Y.Z-rc.N, which the same check rejects — and whose
    #     qualifier-stripped form names a final version that does not exist yet, so the
    #     previews would advertise an unpublished release.
    #
    # Only a final cut moves it, in the same commit as the tag, next to the step that
    # re-renders the previews at that version.
    #
    # Independent of Update-PomVersion's early return as well: a cut interrupted after
    # the version bump leaves the poms on the new version and this property behind, and
    # re-running has to be able to finish the job rather than report nothing to do.
    $content = [System.IO.File]::ReadAllText($pomPath)
    $assetRegex = [regex]'<graphcompose\.examples\.assetVersion>[\w\.\-]+</graphcompose\.examples\.assetVersion>'
    $match = $assetRegex.Match($content)
    if (-not $match.Success) {
        Note "no <graphcompose.examples.assetVersion> in $pomPath — nothing to move"
        return
    }
    if ($match.Value -eq "<graphcompose.examples.assetVersion>$newVersion</graphcompose.examples.assetVersion>") {
        Note "asset version already $newVersion"
        return
    }
    if ($DryRun) {
        Write-Host "    [DRY RUN] asset version -> $newVersion" -ForegroundColor Yellow
        return
    }
    $content = $assetRegex.Replace($content,
        "<graphcompose.examples.assetVersion>$newVersion</graphcompose.examples.assetVersion>", 1)
    [System.IO.File]::WriteAllText($pomPath, $content)
    Note "asset version -> $newVersion"
}

function Get-NextSnapshotVersion($version) {
    # A final release X.Y.Z opens the next patch development line X.Y.(Z+1)-SNAPSHOT.
    # Pre-release versions (rc / beta / alpha) stay on their own cycle, so return
    # $null and let the caller skip the post-release SNAPSHOT bump for them.
    if ($version -match '^(\d+)\.(\d+)\.(\d+)$') {
        return "$($Matches[1]).$($Matches[2]).$([int]$Matches[3] + 1)-SNAPSHOT"
    }
    return $null
}

function Test-ReadmeLatestStable($version) {
    # True when the README 'Latest stable' prose block names $version. Used to verify
    # the block AFTER Step 1 rewrote it — see Update-ReadmeReleaseStatus.
    $readme = Get-Content (Join-Path $repoRoot 'README.md') -Raw
    return $readme -match "\*\*Latest stable\*\*:\s*\[v$([regex]::Escape($version))\]"
}

function Test-RoadmapCurrentStable($version) {
    # True when ROADMAP's 'Current stable' section names $version in bold AND its
    # heading names the same release line. Both halves matter: the heading carries the
    # line ("## Current stable — 2.1") and the body the exact release, so a section
    # that passed on the version alone could still read "Current stable — 2.1" above
    # "**2.2.0** is the current release". Used to verify the section AFTER Step 1
    # touched it — see Update-RoadmapCurrentStable.
    $roadmap = Get-Content (Join-Path $repoRoot 'ROADMAP.md') -Raw
    $section = Get-RoadmapCurrentStableSection $roadmap
    if (-not $section) { return $false }
    if ($section -notmatch "\*\*$([regex]::Escape($version))\*\*") { return $false }
    return (Get-RoadmapSectionLine $section) -eq (Get-VersionLine $version)
}

function Get-VersionLine($version) {
    # "2.2.0" -> "2.2". The release line a version belongs to.
    if ($version -match '^(\d+\.\d+)\.\d+') { return $Matches[1] }
    return $null
}

function Get-RoadmapSectionLine($section) {
    # The line named in the '## Current stable — X.Y' heading, or $null when the
    # heading carries no line.
    if ($section -match '##\s+Current stable\s*[—-]\s*(\d+\.\d+)') { return $Matches[1] }
    return $null
}

function Get-RoadmapUpcomingHeading($content, $line) {
    # The literal '## Upcoming — X.Y' heading for $line, or $null. This is how a
    # maintainer prepares the next release line: 'Current stable' keeps naming the
    # version that is actually published — so VersionConsistencyGuardTest stays green
    # on a -SNAPSHOT develop — while the prose for the line being cut waits beside it,
    # labelled as not yet released. The cut promotes it.
    $pattern = '##\s+Upcoming\s*[—-]\s*' + [regex]::Escape($line) + '\b.*'
    $match = [regex]::Match($content, $pattern)
    if ($match.Success) { return $match.Value.TrimEnd() }
    return $null
}

function Get-RoadmapUpcomingSection($content, $heading) {
    # The staged section's whole body, heading through the next '## '. The heading alone
    # says which line is staged; the body is what actually becomes 'Current stable', so
    # it is the half that has to be checked before anything is written.
    $start = $content.IndexOf($heading)
    if ($start -lt 0) { return $null }
    $next = $content.IndexOf("`n## ", $start + 1)
    if ($next -lt 0) { return $content.Substring($start) }
    return $content.Substring($start, $next - $start)
}

function Assert-RoadmapReadyForCut($roadmapPath, $newVersion) {
    # Step 0. The roadmap edit itself happens in Step 1, by which point every pom and
    # README has already been rewritten — so a refusal there leaves a dirty tree to
    # unwind by hand. Everything that can refuse is decided here, before the first
    # write, and this function only reads.
    if (-not (Test-Path $roadmapPath)) { return }
    $content = Get-Content $roadmapPath -Raw
    $section = Get-RoadmapCurrentStableSection $content
    if (-not $section) {
        throw "ROADMAP.md has no '## Current stable' section — VersionConsistencyGuardTest requires one, so the Step 5 verify would fail."
    }

    $targetLine = Get-VersionLine $newVersion
    $sectionLine = Get-RoadmapSectionLine $section

    # A patch inside the line already described, or a section prepared by hand: both
    # are handled by Step 1 without further input.
    if ($sectionLine -eq $targetLine) { return }
    if (Test-RoadmapCurrentStable $newVersion) { return }

    $upcoming = Get-RoadmapUpcomingHeading $content $targetLine
    if (-not $upcoming) {
        throw @"
ROADMAP.md '## Current stable' describes the $sectionLine line, but this cut is $newVersion ($targetLine).
Rewriting the version alone would leave the heading and the prose describing $sectionLine.

Prepare the new line before cutting, in a commit of its own:

  ## Upcoming — $targetLine

  **$newVersion** … what this line leads with …

Put that section immediately above '## Current stable — $sectionLine' and leave the current
section naming the published release — the version guard holds it to what is on Central, so a
develop that already claimed $newVersion would fail its own build. The cut promotes 'Upcoming'
to 'Current stable' and demotes $sectionLine to 'Previously'.
"@
    }

    # The promotion renames headings in place, so the prepared section has to be the one
    # immediately above the section it replaces — not merely somewhere above it, or the
    # promoted release lands under an unrelated heading.
    $upcomingSection = Get-RoadmapUpcomingSection $content $upcoming
    $currentHeading = $section.Split("`n")[0].TrimEnd()
    $afterUpcoming = $content.Substring($content.IndexOf($upcoming) + $upcomingSection.Length)
    if (-not $afterUpcoming.TrimStart("`r", "`n").StartsWith($currentHeading)) {
        throw "ROADMAP.md '$upcoming' must sit immediately above '$currentHeading'. The cut promotes it in place, so anything between the two would end up under the promoted heading."
    }

    # And the body has to carry a version to promote. The heading says which line is
    # staged; the promotion writes the release. Without a bolded X.Y.Z in the body the
    # version substitution is a silent no-op, the roadmap is written anyway, and the cut
    # fails at the Step 2b re-check — by which point every pom and README has moved. So
    # the body is parsed here, before the first write.
    if ($upcomingSection -notmatch '\*\*\d+\.\d+\.\d+\*\*') {
        throw @"
ROADMAP.md '$upcoming' carries no bolded version for the cut to promote.
Give the section the release it stages, so the promoted text names it:

  $upcoming

  **$newVersion** … what this line leads with …
"@
    }
    $staged = [regex]::Match($upcomingSection, '\*\*(\d+\.\d+\.\d+)\*\*').Groups[1].Value
    if ((Get-VersionLine $staged) -ne $targetLine) {
        throw "ROADMAP.md '$upcoming' stages **$staged**, which is not on the $targetLine line this cut releases ($newVersion). The heading and the version it stages must agree."
    }
}

function Get-RoadmapCurrentStableSection($content) {
    # The '## Current stable' section body, up to the next '## ' heading. Everything
    # below that heading is per-release history and must not be touched.
    $start = $content.IndexOf('## Current stable')
    if ($start -lt 0) { return $null }
    $next = $content.IndexOf("`n## ", $start + 1)
    if ($next -lt 0) { return $content.Substring($start) }
    return $content.Substring($start, $next - $start)
}

function Update-RoadmapCurrentStable($roadmapPath, $newVersion) {
    # ROADMAP's 'Current stable' section names the live release, and
    # VersionConsistencyGuardTest holds it to a published version. Step 5 runs
    # `mvnw clean verify` AFTER the poms are already at the final version, so a cut that
    # left this section behind would fail its own gate: the guard would read the pom's
    # X.Y.Z and find the previous release still named here. The README block is rewritten
    # for exactly this reason (Update-ReadmeReleaseStatus) — this is the same contract for
    # the other page that makes a claim about what is live.
    #
    # FINAL releases only, like the README block: a pre-release never reaches Maven
    # Central, so the section keeps naming the last stable version a reader can resolve.
    #
    # Only the bolded version token in that section is rewritten; the maintainer's prose,
    # and every per-release section below it, are left alone.
    if (-not (Test-Path $roadmapPath)) {
        Note "skip (no file): $roadmapPath"
        return
    }
    $content = Get-Content $roadmapPath -Raw
    $section = Get-RoadmapCurrentStableSection $content
    if (-not $section) {
        throw "ROADMAP.md has no '## Current stable' section to update — VersionConsistencyGuardTest requires one, so Step 5 would fail."
    }

    $targetLine = Get-VersionLine $newVersion
    $sectionLine = Get-RoadmapSectionLine $section

    # Already correct — a section prepared by hand, or a re-run. Not an error: throwing
    # here made a correctly-prepared 2.2 section abort the cut, claiming the version was
    # missing when it was the only thing present.
    if ((Test-RoadmapCurrentStable $newVersion)) {
        Note "ROADMAP.md 'Current stable' already names $newVersion"
        return
    }

    # A patch within the line the section already describes: the heading and the prose
    # are about this line, so swapping the version is the whole edit.
    #
    # A different line is not that. The section's prose describes the previous line's
    # headline feature — rewriting one token would leave "Current stable — 2.1" above
    # "**2.2.0** is the current release", internally contradictory and green under every
    # guard, since each only asks whether the version is published. What the new line
    # needs is a paragraph only the maintainer can write, and Step 0 has already refused
    # the cut if one is not waiting. Here it is promoted: the prepared 'Upcoming'
    # section becomes 'Current stable', and the line it replaces becomes 'Previously'.
    if ($sectionLine -ne $targetLine) {
        $upcoming = Get-RoadmapUpcomingHeading $content $targetLine
        if (-not $upcoming) {
            throw "ROADMAP.md has no '## Upcoming — $targetLine' section to promote (Step 0 should have caught this)."
        }
        $currentHeading = $section.Split("`n")[0].TrimEnd()
        # Old heading first: renaming 'Upcoming' first would leave two sections briefly
        # calling themselves 'Current stable', and the second rename would hit the wrong one.
        $promoted = $content.Replace($currentHeading, "## Previously — $sectionLine")
        $promoted = $promoted.Replace($upcoming, "## Current stable — $targetLine")

        $promotedSection = Get-RoadmapCurrentStableSection $promoted
        if ($promotedSection -notmatch "\*\*$([regex]::Escape($newVersion))\*\*") {
            $promotedSection2 = [regex]::Replace($promotedSection, '\*\*\d+\.\d+\.\d+\*\*', "**$newVersion**", 1)
            $promoted = $promoted.Replace($promotedSection, $promotedSection2)
        }

        # Checked in memory, before anything reaches disk. Step 0 has already rejected
        # the states that get here wrong, and this is the backstop for the ones it did
        # not think of: a promotion that produced no usable section, or one that still
        # does not name the release, must not be written and then discovered at Step 2b
        # with every pom already bumped.
        $result = Get-RoadmapCurrentStableSection $promoted
        if (-not $result) {
            throw "the roadmap promotion produced no '## Current stable' section — refusing to write it."
        }
        if ($result -notmatch "\*\*$([regex]::Escape($newVersion))\*\*") {
            throw "the roadmap promotion did not leave '## Current stable' naming $newVersion — refusing to write it. Section was:`n$result"
        }
        if ((Get-RoadmapSectionLine $result) -ne $targetLine) {
            throw "the roadmap promotion left '## Current stable' on a different line than $targetLine — refusing to write it."
        }
        if ($promoted -match '##\s+Upcoming\s*[—-]\s*' + [regex]::Escape($targetLine) + '\b') {
            throw "the roadmap promotion left the staged '## Upcoming — $targetLine' heading behind — refusing to write it."
        }

        if ($DryRun) {
            Write-Host "    [DRY RUN] ROADMAP.md promote 'Upcoming - $targetLine' -> 'Current stable', demote $sectionLine" -ForegroundColor Yellow
            return
        }
        Set-Content -Path $roadmapPath -Value $promoted -NoNewline
        Note "ROADMAP.md promoted 'Upcoming — $targetLine' to 'Current stable' ($newVersion); $sectionLine moved to 'Previously'"
        return
    }

    $updated = [regex]::Replace($section, '\*\*\d+\.\d+\.\d+\*\*', "**$newVersion**", 1)
    if ($updated -eq $section) {
        throw "ROADMAP.md '## Current stable' section names no bolded X.Y.Z version to update — VersionConsistencyGuardTest would fail at Step 5."
    }
    if ($DryRun) {
        Write-Host "    [DRY RUN] ROADMAP.md 'Current stable' -> $newVersion" -ForegroundColor Yellow
        return
    }
    Set-Content -Path $roadmapPath -Value $content.Replace($section, $updated) -NoNewline
    Note "ROADMAP.md 'Current stable' -> $newVersion"
}

function Move-ReleaseStatusProse($content) {
    # Promotes the 'In development' sentence onto the 'Latest stable' half and leaves the
    # lower half with the line that says where the detail lives.
    #
    # Only when there is a sentence to promote. After a cut the lower half carries the
    # bare CHANGELOG pointer, and the next patch on the same line has no new story — its
    # headline is the one the line opened with, which is already sitting above. Promoting
    # the pointer would delete that headline and leave the release advertised by nothing.
    $stableLine = [regex]'(?m)^(?<head>>\s*🟢\s*\*\*Latest stable\*\*:\s*\[v[\w\.\-]+\]\([^)]*\)\s*&mdash;\s*)(?<prose>.+)$'
    $devLine = [regex]'(?m)^(?<head>>.*?🟡\s*\*\*In development\*\*:\s*v[\w\.\-]+\s+on\s+`develop`\s*&mdash;\s*)(?<prose>.+)$'

    $stableMatch = $stableLine.Match($content)
    $devMatch = $devLine.Match($content)
    if (-not $stableMatch.Success -or -not $devMatch.Success) {
        # Nothing recognisable to move. The version tokens are rewritten by the caller
        # either way, and Assert-ReleaseMetadata refuses a block it cannot read.
        return $content
    }

    $promoted = $devMatch.Groups['prose'].Value.Trim()
    if ($promoted -match '^(?i)see \[CHANGELOG') {
        Note "README release-status: nothing staged under 'In development' — prose left as it is"
        return $content
    }

    $content = $content.Replace($devMatch.Value,
        $devMatch.Groups['head'].Value + 'see [CHANGELOG.md](./CHANGELOG.md).')
    return $content.Replace($stableMatch.Value, $stableMatch.Groups['head'].Value + $promoted)
}

function Update-ReadmeReleaseStatus($readmePath, $newVersion) {
    # The README 'Release status' blockquote carries two halves:
    #
    #   > 🟢 **Latest stable**: [vX.Y.Z](…/releases/tag/vX.Y.Z) — …
    #   >  · 🟡 **In development**: vX.Y.(Z+1) on `develop` — …
    #
    # It used to be a maintainer pre-cut hand-edit, gated in Step 0. That forced a
    # false state: to leave `main` correct after the tag, `develop` had to advertise
    # an unpublished version as "latest stable" for the whole cycle, with a release
    # link that 404s. The script owns the block now — Step 1 promotes the in-development
    # half to latest-stable and opens the next patch line — so `develop` stays truthful
    # between releases and the release commit still carries the right text to `main`.
    #
    # The prose moves with the version, because the sentence belongs to the release
    # rather than to the half it sits in: the story a maintainer writes under 'In
    # development' is the story of the version being cut, and leaving it behind would
    # publish the new version under the previous line's headline while advertising the
    # work that just shipped as still to come.
    if (-not (Test-Path $readmePath)) {
        Note "skip (no file): $readmePath"
        return
    }
    $content = Get-Content $readmePath -Raw
    $next = Get-NextSnapshotVersion $newVersion
    $nextVersion = if ($next) { $next -replace '-SNAPSHOT$', '' } else { $null }

    $stable = [regex]'(?<=\*\*Latest stable\*\*:\s*\[v)[\w\.\-]+(?=\])'
    $stableUrl = [regex]'(?<=/releases/tag/v)[\w\.\-]+(?=\))'
    $inDev = [regex]'(?<=\*\*In development\*\*:\s*v)[\w\.\-]+'

    $updated = Move-ReleaseStatusProse $content
    $updated = $stable.Replace($updated, $newVersion, 1)
    $updated = $stableUrl.Replace($updated, $newVersion, 1)
    if ($nextVersion) {
        $updated = $inDev.Replace($updated, $nextVersion, 1)
    }

    if ($updated -eq $content) {
        Note "README release-status block already names v$newVersion"
        return
    }
    if ($DryRun) {
        Note "[DRY RUN] README release status -> latest stable v$newVersion, in development v$nextVersion"
        return
    }
    [System.IO.File]::WriteAllText($readmePath, $updated)
    Note "README release status -> latest stable v$newVersion, in development v$nextVersion"
}

function Assert-ReleaseMetadata($version, $isFinalRelease) {
    # Fast, build-free validation of the metadata cut-release itself rewrote in Steps 1-2.
    # Runs at Step 2b — after those mutations, before commit/tag; VersionConsistencyGuardTest
    # re-checks it in the verify gate. The maintainer-authored README 'Latest stable' block
    # is validated earlier, in Step 0 (Test-ReadmeLatestStable). The CHANGELOG-date and
    # install-snippet checks are FINAL-release only: a pre-release carries no dated CHANGELOG
    # entry (it is cut against the upcoming final's notes) and deliberately keeps the Central
    # snippets on the last stable version. The pom-version check applies to both — the poms
    # move to the (pre-)release version either way.
    $problems = @()

    if ($isFinalRelease) {
        # 1. CHANGELOG carries a DATED entry for this version (Step 2 flips Planned -> dated).
        $changelog = Get-Content (Join-Path $repoRoot 'CHANGELOG.md') -Raw
        if ($changelog -notmatch "(?m)^## v$([regex]::Escape($version))\s+[—-]\s+\d{4}-\d{2}-\d{2}\b") {
            $problems += "CHANGELOG.md has no dated '## v$version - YYYY-MM-DD' entry (still 'Planned', or missing)."
        }

        # 2. README Maven install snippet advertises this version (Step 1 rewrites it; the
        #    full per-module + Gradle + showcase check is VersionConsistencyGuardTest in the
        #    verify gate — this is the fast representative check).
        $readme = Get-Content (Join-Path $repoRoot 'README.md') -Raw
        $snippet = [regex]::Match($readme, '<artifactId>graph-compose</artifactId>\s*<version>v?([\w\.\-]+)</version>')
        if (-not $snippet.Success) {
            $problems += "README.md has no graph-compose Maven install snippet (<artifactId>graph-compose</artifactId> ... <version>...</version>)."
        } elseif ($snippet.Groups[1].Value -ne $version) {
            $problems += "README.md install snippet is $($snippet.Groups[1].Value), expected $version."
        }

        # 2b. README release-status block names this version as latest stable (Step 1
        #     rewrites it; this is the post-mutation verification that replaced the old
        #     pre-cut hand-edit gate).
        if (-not (Test-ReadmeLatestStable $version)) {
            $problems += "README.md release-status block does not name v$version as 'Latest stable'."
        }

        # 2c. ROADMAP's 'Current stable' section names this version (Step 1 rewrites it).
        #     Held here for the same reason as 2b: VersionConsistencyGuardTest reads it
        #     during the Step 5 verify gate, so a section left behind fails the cut after
        #     the poms have already moved.
        if (-not (Test-RoadmapCurrentStable $version)) {
            $problems += "ROADMAP.md 'Current stable' section does not name $version."
        }
    }

    # 3. Every train pom's own <version> is this version (belt-and-suspenders ahead
    #    of the verify-gate guard; fonts/emoji version independently and are skipped).
    foreach ($pom in @('core/pom.xml', 'pom.xml', 'render-pdf/pom.xml', 'render-docx/pom.xml',
            'render-pptx/pom.xml', 'templates/pom.xml', 'testing/pom.xml', 'wrapper/pom.xml', 'bundle/pom.xml')) {
        $p = Join-Path $repoRoot $pom
        if (Test-Path $p) {
            $m = [regex]::Match((Get-Content $p -Raw), '<version>([\w\.\-]+)</version>')
            if ($m.Success -and $m.Groups[1].Value -ne $version) {
                $problems += "$pom <version> is $($m.Groups[1].Value), expected $version."
            }
        }
    }

    if ($problems.Count -gt 0) {
        throw ("Release metadata validation failed:`n  - " + ($problems -join "`n  - "))
    }
    if ($isFinalRelease) {
        Note "release metadata: CHANGELOG dated, install snippet + train poms consistent OK"
    } else {
        Note "release metadata (pre-release): train poms consistent OK (snippets/Latest-stable left on last stable)"
    }
}

function Update-ReadmeInstallVersion($readmePath, $newVersion) {
    if (-not (Test-Path $readmePath)) {
        Note "skip (no file): $readmePath"
        return
    }
    $content = Get-Content $readmePath -Raw
    $tag = "v$newVersion"
    $changed = $false

    # The README Maven Central install snippets pin the published version
    # (X.Y.Z, no `v` prefix). They must flip in the SAME commit the release
    # tag is cut from, so a new user who copy-pastes the README resolves
    # the version this release actually publishes (Phase 2.3 of the
    # release skill: README version flips at release-execution time,
    # never earlier). Every train coordinate the page names carries it, in both
    # forms:
    #   Maven:  <artifactId>graph-compose[-module]</artifactId><version>X.Y.Z</version>
    #   Gradle: implementation("io.github.demchaav:graph-compose[-module]:X.Y.Z")
    # That is graph-compose itself and any module the README tells a reader to add
    # beside it — graph-compose-testing at test scope, for one. Matching the bare
    # coordinate alone left that snippet a release behind on v2.4.0. As in
    # Update-ModuleReadmeInstallVersion, graph-compose-fonts and graph-compose-emoji
    # are excluded: they ship on their own fonts-v* / emoji-v* tags.
    # Lookbehind/lookahead so only the version token is rewritten. A
    # secondary fallback handles the legacy JitPack format
    # (<artifactId>GraphCompose</artifactId> / GraphCompose:vX.Y.Z) so
    # the script still works if a future change re-introduces a JitPack
    # snippet for documentation purposes.
    $mavenCentralRegex = [regex]'(?<=<artifactId>graph-compose(?!-fonts|-emoji)[\w\-]*</artifactId>\s*<version>)v?[\w\.\-]+(?=</version>)'
    $afterMaven = $mavenCentralRegex.Replace($content, $newVersion)
    if ($content -ne $afterMaven) {
        $content = $afterMaven
        $changed = $true
        Note "bumped README Maven Central snippet -> $newVersion"
    } else {
        $mavenLegacyRegex = [regex]'(?<=<artifactId>GraphCompose</artifactId>\s*<version>)v?[\w\.\-]+(?=</version>)'
        $afterMavenLegacy = $mavenLegacyRegex.Replace($content, $tag, 1)
        if ($content -ne $afterMavenLegacy) {
            $content = $afterMavenLegacy
            $changed = $true
            Note "bumped README legacy JitPack Maven snippet -> $tag"
        }
    }

    $gradleCentralRegex = [regex]'(?<=io\.github\.demchaav:graph-compose(?!-fonts|-emoji)[\w\-]*:)v?[\w\.\-]+(?=")'
    $afterGradle = $gradleCentralRegex.Replace($content, $newVersion)
    if ($content -ne $afterGradle) {
        $content = $afterGradle
        $changed = $true
        Note "bumped README Maven Central Gradle snippet -> $newVersion"
    } else {
        $gradleLegacyRegex = [regex]'(?<=:GraphCompose:)v?[\w\.\-]+(?=")'
        $afterGradleLegacy = $gradleLegacyRegex.Replace($content, $tag, 1)
        if ($content -ne $afterGradleLegacy) {
            $content = $afterGradleLegacy
            $changed = $true
            Note "bumped README legacy JitPack Gradle snippet -> $tag"
        }
    }

    if (-not $changed) {
        Note "no change: README install snippets (already $tag?)"
        return
    }

    if ($DryRun) {
        Write-Host "    [DRY RUN] README install snippets -> $tag" -ForegroundColor Yellow
    } else {
        [System.IO.File]::WriteAllText($readmePath, $content)
    }
}

function Update-ModuleReadmeInstallVersion($readmePath, $newVersion) {
    # Per-module READMEs carry copy-paste install snippets for THEIR OWN train
    # artifact (Maven + Gradle). Bump every occurrence — unlike the root README
    # there is no legacy-format fallback. Also used for documentation pages that
    # carry a train install snippet; a page names more than one coordinate, so the
    # match cannot lean on "one file, one coordinate" the way a module README can.
    # graph-compose-fonts and graph-compose-emoji ship on their own fonts-v* /
    # emoji-v* tags, so they are excluded explicitly here rather than by the
    # caller's choice of file — an engine cut must never rewrite their version,
    # wherever their snippet turns up.
    if (-not (Test-Path $readmePath)) {
        Note "skip (no file): $readmePath"
        return
    }
    $content = Get-Content $readmePath -Raw
    $changed = $false

    $mavenRegex = [regex]'(?<=<artifactId>graph-compose(?!-fonts|-emoji)[\w\-]*</artifactId>\s*<version>)v?[\w\.\-]+(?=</version>)'
    $afterMaven = $mavenRegex.Replace($content, $newVersion)
    if ($content -ne $afterMaven) {
        $content = $afterMaven
        $changed = $true
        Note "bumped module README Maven snippet: $readmePath -> $newVersion"
    }

    $gradleRegex = [regex]'(?<=io\.github\.demchaav:graph-compose(?!-fonts|-emoji)[\w\-]*:)v?[\w\.\-]+(?=")'
    $afterGradle = $gradleRegex.Replace($content, $newVersion)
    if ($content -ne $afterGradle) {
        $content = $afterGradle
        $changed = $true
        Note "bumped module README Gradle snippet: $readmePath -> $newVersion"
    }

    if (-not $changed) {
        Note "no change: $readmePath (version already $newVersion?)"
        return
    }

    if ($DryRun) {
        Write-Host "    [DRY RUN] Bump $readmePath install snippets -> $newVersion" -ForegroundColor Yellow
    } else {
        [System.IO.File]::WriteAllText($readmePath, $content)
    }
}

function Update-ReleaseSmokeDefaultVersion($repoRoot, $newVersion) {
    # The consumer-smoke harness hard-codes the version it tests when none is
    # passed. Left behind, a post-release run that accepts the prefilled default
    # re-verifies the PREVIOUS release and reports green — the one failure mode a
    # release gate must not have. Each pattern is anchored to its own construct so
    # a bump cannot smear across unrelated version strings in the same file.
    #
    # The consumer projects carry that default a second time, in the <gc.version>
    # each pom falls back to when the runner passes none. Every runner does pass one,
    # so the fallback decides nothing on a normal run — which is why it sat two
    # releases behind until Dependabot opened a PR to move it. It is still a published
    # version written down in the repository, so it moves with the release.
    #
    # Found rather than listed: the projects are one per published coordinate
    # combination, so the set grows when a coordinate does, and a list here would be a
    # second place to remember that.
    $targets = @(
        @{ Path = 'scripts/release-smoke/run.sh';        Pattern = '(?<=^GC_VERSION=")[\w\.\-]+(?=")';               Label = 'run.sh default' },
        @{ Path = 'scripts/release-smoke/run.sh';        Pattern = '(?<=tests gc\.version=)[\w\.\-]+';                Label = 'run.sh usage' },
        @{ Path = 'scripts/release-smoke/run.ps1';       Pattern = "(?<=\[string\]\`$Version = ')[\w\.\-]+(?=')";     Label = 'run.ps1 default' },
        @{ Path = 'scripts/release-smoke/run.ps1';       Pattern = '(?<=# isolated, tests )[\w\.\-]+';                Label = 'run.ps1 usage' },
        @{ Path = '.github/workflows/release-smoke.yml'; Pattern = "(?<=^\s{8}default: ')[\w\.\-]+(?=')";             Label = 'workflow input default' },
        @{ Path = 'scripts/release-smoke/README.md';     Pattern = '(?<=defaults to the current published release \(`)[\w\.\-]+(?=`\))'; Label = 'README prose' }
    )

    $consumerRoot = Join-Path $repoRoot 'scripts/release-smoke'
    if (Test-Path $consumerRoot) {
        foreach ($project in Get-ChildItem $consumerRoot -Directory | Sort-Object Name) {
            if (Test-Path (Join-Path $project.FullName 'pom.xml')) {
                $targets += @{
                    Path    = "scripts/release-smoke/$($project.Name)/pom.xml"
                    Pattern = '(?<=<gc\.version>)[\w\.\-]+(?=</gc\.version>)'
                    Label   = "$($project.Name) fallback"
                }
            }
        }
    }

    foreach ($target in $targets) {
        $path = Join-Path $repoRoot $target.Path
        if (-not (Test-Path $path)) {
            Note "skip (no file): $($target.Path)"
            continue
        }
        $content = Get-Content $path -Raw
        $updated = [regex]::Replace($content, $target.Pattern, $newVersion, 'Multiline')
        if ($content -eq $updated) {
            Note "no change: $($target.Path) [$($target.Label)] (already $newVersion?)"
            continue
        }
        if ($DryRun) {
            Write-Host "    [DRY RUN] Bump $($target.Path) [$($target.Label)] -> $newVersion" -ForegroundColor Yellow
        } else {
            [System.IO.File]::WriteAllText($path, $updated)
            Note "bumped release-smoke $($target.Label): $($target.Path) -> $newVersion"
        }
    }
}

function Update-SiteReleaseData($releaseDataPath, $newVersion) {
    if (-not (Test-Path $releaseDataPath)) {
        Note "skip (no file): $releaseDataPath"
        return
    }
    $content = Get-Content $releaseDataPath -Raw
    $tag = "v$newVersion"
    $changed = $false

    # web/index.html is generated (scripts/site/build.mjs renders web-src/), so the version can
    # no longer be rewritten in the page: the next build would overwrite the release's own edit
    # with whatever the source still said, and the drift check would go red on main immediately
    # after the cut. It is written down once, here, and the build injects it into the seven spots
    # that do NOT inherit from the pom — the release-context block the page itself reads, the
    # JSON-LD a crawler reads, and the hero badge and both install snippets a visitor reads. They
    # once sat at v1.6.1 while the library shipped v1.6.4, and VersionConsistencyGuardTest still
    # holds every occurrence of all seven in the built page.
    #
    # Two values carry all of them: the bare semver the Maven Central coordinates use, and the
    # v-prefixed tag the badge and the release tag use. EVERY occurrence of each pattern moves,
    # and a pattern matching nothing stops the cut — a spot that quietly stops matching used to
    # leave this function reporting success while publishing the previous version.
    $replacements = @(
        @{ Regex = [regex]'(?<="stableVersion": ")v?[\w\.\-]+(?=")'; Value = $newVersion; Label = 'stableVersion' },
        @{ Regex = [regex]'(?<="releaseTag": ")v?[\w\.\-]+(?=")';    Value = $tag;        Label = 'releaseTag' }
    )

    foreach ($r in $replacements) {
        $hits = $r.Regex.Matches($content)
        if ($hits.Count -eq 0) {
            throw ("web-src/data/release.json: nothing matches the $($r.Label) pattern. That spot has " +
                   "moved or been renamed, and a cut that skipped it would publish a page still naming " +
                   "the previous release. Fix the pattern or the file, then re-run.")
        }
        $after = $r.Regex.Replace($content, $r.Value)
        if ($content -ne $after) {
            $content = $after
            $changed = $true
            Note "bumped release data $($r.Label) -> $($r.Value) ($($hits.Count)x)"
        }
    }

    if (-not $changed) {
        # ${tag}, not $tag: PowerShell reads `$tag?` as a variable named `tag?`, so this
        # notice spent its life telling a maintainer the page was already on nothing.
        Note "no change: web-src/data/release.json (already ${tag}?)"
        return
    }

    if ($DryRun) {
        Write-Host "    [DRY RUN] web-src/data/release.json version -> $tag" -ForegroundColor Yellow
    } else {
        [System.IO.File]::WriteAllText($releaseDataPath, $content)
    }
}

function Build-ShowcaseSite {
    # The site's pages — web/index.html, web/sitemap.xml, the documentation page and a page per
    # catalogue card — are generated from web-src/ AND from the catalogue, so they are rebuilt once
    # both have settled: after the version data moved, and after the showcase sync rewrote
    # web/examples.json. Building earlier renders them from a catalogue the cut then replaces, which
    # ships an index missing whatever the sync added and no page for it. Skipped on a tree with no
    # site source: the 1.x line has none.
    $build = Join-Path $repoRoot 'scripts/site/build.mjs'
    if (-not (Test-Path $build)) {
        Note 'skip (no site build): scripts/site/build.mjs'
        return
    }
    Run "node `"$build`""
}

function Get-GeneratedPagePathspecs {
    # The pages the site build writes beyond web/index.html and web/sitemap.xml, as the pathspecs
    # that stage them: the documentation page at web/documentation/index.html, and one page per
    # catalogue card at web/<category>/<group>/<id>/index.html. A glob stages a page the build
    # added, rewrote or deleted alike. web/showcase/ is excluded outright rather than trusted to hold
    # no index.html at those depths: its churn is what the cut restores, never what it commits here.
    # Empty on a tree with no site build: a pathspec that matches nothing fails `git add`, and
    # Invoke-Git stops the cut on it.
    if (Test-Path (Join-Path $repoRoot 'scripts/site/build.mjs')) {
        return @(':(glob)web/*/index.html', ':(glob)web/*/*/*/index.html', ':(exclude)web/showcase')
    }
    return @()
}

function Get-ReleaseCommitPathspecs($isFinalRelease, $skipShowcase) {
    # Every path the release commit stages except the generated pages, which carry an
    # :(exclude) and therefore stage through an `add` of their own. Lifted out of Step 6 so a
    # guard can run the real list rather than a transcription of it: the list is where the
    # v2.4.1 staging defect lived, and the guard that owned the pathspecs was testing
    # Get-GeneratedPagePathspecs alone, which is correct in isolation. Reads $repoRoot from
    # the caller scope, as the roadmap functions do.
    # Version/doc files always ship; the showcase files only when it was regenerated.
    $commitFiles = @(
        'core/pom.xml',
        'pom.xml',
        'bundle/pom.xml',
        'render-pdf/pom.xml',
        'render-docx/pom.xml',
        'render-pptx/pom.xml',
        'templates/pom.xml',
        'testing/pom.xml',
        'wrapper/pom.xml',
        'examples/pom.xml',
        'benchmarks/pom.xml',
        'README.md',
        'ROADMAP.md',
        'CHANGELOG.md',
        # The generated page and the data it is generated from. Staging only the page would tag
        # a release whose source still names the previous one; staging only the data would tag
        # one whose published page does.
        'web/index.html',
        'web/sitemap.xml',
        'web-src/data/release.json',
        # Bumped by Update-ReleaseSmokeDefaultVersion so the post-release smoke run
        # defaults to the version just published, not the previous one.
        'scripts/release-smoke/run.sh',
        'scripts/release-smoke/run.ps1',
        'scripts/release-smoke/README.md',
        '.github/workflows/release-smoke.yml'
    )
    # qa + coverage exist only in the 2.0 aggregator layout; add them to the commit
    # only when present so the script stays layout-agnostic (the 1.x single-artifact
    # tree has neither) — mirroring Update-PomVersion's skip-if-absent guard. On a 2.0
    # checkout both are present; Step 5's version guard fails first if either is missing.
    foreach ($modulePom in @('qa/pom.xml', 'coverage/pom.xml')) {
        if (Test-Path (Join-Path $repoRoot $modulePom)) {
            $commitFiles += $modulePom
        }
    }
    # The consumer-smoke projects' own poms carry the same fallback version
    # Update-ReleaseSmokeDefaultVersion bumps in run.sh / run.ps1 above, and
    # VersionConsistencyGuardTest holds every one of them to the published release.
    # Enumerated rather than listed, so a project added under scripts/release-smoke/
    # is staged the day it appears: listing them by hand is how they were left out of
    # the v2.2.1 commit, which bumped them in the working tree, passed Step 5 against
    # that tree, and then tagged a commit the same guard fails on.
    $smokeRoot = Join-Path $repoRoot 'scripts/release-smoke'
    if (Test-Path $smokeRoot) {
        foreach ($project in Get-ChildItem -Path $smokeRoot -Directory | Sort-Object Name) {
            $smokePom = "scripts/release-smoke/$($project.Name)/pom.xml"
            if (Test-Path (Join-Path $repoRoot $smokePom)) {
                $commitFiles += $smokePom
            }
        }
    }
    # Per-module READMEs carry version-bumped install snippets (2.0 layout only).
    foreach ($moduleReadme in @('core/README.md', 'render-pdf/README.md', 'render-docx/README.md',
            'render-pptx/README.md', 'templates/README.md', 'testing/README.md',
            'wrapper/README.md', 'bundle/README.md')) {
        if (Test-Path (Join-Path $repoRoot $moduleReadme)) {
            $commitFiles += $moduleReadme
        }
    }
    # Documentation pages carrying a train install snippet, bumped alongside the
    # module READMEs in Step 1.
    foreach ($docPage in @('docs/troubleshooting.md')) {
        if (Test-Path (Join-Path $repoRoot $docPage)) {
            $commitFiles += $docPage
        }
    }
    # The knowledge surfaces embed the reactor version, so Step 5c regenerated
    # them at $Version and they ship in the release commit — a pack still naming
    # the -SNAPSHOT fails release.yml's tag-time --check after the tag is
    # already pushed. Staged as a directory: the generated files are exactly
    # what changed under it (Step 0 required a clean tree), and the add stages
    # nothing when the regen was skipped.
    if (Test-Path (Join-Path $repoRoot 'knowledge')) {
        $commitFiles += 'knowledge'
    }
    # The README assets ride along whenever they were re-rendered — every final cut,
    # -SkipShowcase or not, since that flag is about the published site and these ship
    # in the repository. A pre-release leaves them alone, so it stages nothing here.
    if ($isFinalRelease) {
        $commitFiles += @(
            'assets/readme/examples',
            'assets/readme/repository_showcase_render.png'
        )
    }
    if (-not $skipShowcase) {
        $commitFiles += @(
            'examples/src/main/java/com/demcha/examples/support/ShowcaseMetadata.java',
            'web/examples.json',
            'web/showcase'
        )
    }
    return $commitFiles
}


function Update-ShowcaseGhBase($newRef) {
    if (-not (Test-Path $showcaseMetadata)) {
        throw "ShowcaseMetadata.java not found: $showcaseMetadata"
    }
    $content = Get-Content $showcaseMetadata -Raw
    $regex = [regex]'private static final String GH_BASE = "https://github\.com/DemchaAV/GraphCompose/blob/[^"]+";'
    $newLine = "private static final String GH_BASE = `"https://github.com/DemchaAV/GraphCompose/blob/$newRef`";"
    $newContent = $regex.Replace($content, $newLine, 1)
    if ($content -eq $newContent) {
        Note "no change: ShowcaseMetadata GH_BASE (already $newRef)"
        return $false
    }
    if ($DryRun) {
        Write-Host "    [DRY RUN] ShowcaseMetadata GH_BASE -> /blob/$newRef" -ForegroundColor Yellow
    } else {
        [System.IO.File]::WriteAllText($showcaseMetadata, $newContent)
        Note "GH_BASE -> /blob/$newRef"
    }
    return $true
}

function Build-ExampleCatalogue {
    # Renders the whole example catalogue into examples/target/generated-pdfs at the
    # version the poms now carry. Both the published site and the committed previews
    # are copied out of that tree, so it is built once and read twice.
    # Quote the -D argument: PowerShell's call operator drops the leading
    # '-D' on the way to mvnw.cmd, so Maven sees ".mainClass=..." as a
    # lifecycle phase. Wrapping the whole token in quotes preserves it
    # as a single literal argument.
    $execProp = '"-Dexec.mainClass=com.demcha.examples.support.ShowcaseSync"'
    $generateProp = '"-Dexec.mainClass=com.demcha.examples.GenerateAllExamples"'
    # The examples module depends on these bumped SNAPSHOT siblings (not on
    # Central); each must be installed before exec:java can resolve them. Keep
    # this list in lockstep with examples/pom.xml — a module the examples depend
    # on but that is missing here fails Step 4 with "Could not find artifact
    # …:<new version>", because the just-bumped version exists nowhere yet.
    # ReleaseScriptInstallListGuardTest fails the build if the two drift apart.
    #
    # ORDER IS PART OF THE CONTRACT, not presentation. Each module is installed on
    # its own, so anything it needs must already be in the local repository at the
    # just-bumped version — and that version exists nowhere else, not in the
    # reactor and not on Central. Two edges matter:
    #   render-pdf  before render-pptx and wrapper  (compile scope)
    #   testing     before render-pptx              (test scope, since #407)
    # The second was wrong from the moment render-pptx took that dependency, and
    # stayed invisible: a cut only fails on it when the local repository does not
    # already hold graph-compose-testing at the new version, which is the normal
    # state of a clean machine. The 2.1.1 cut hit it and stopped at Step 4 —
    # before any commit, tag or push, which is the one thing that went right.
    $exampleSnapshotSiblings = @('render-pdf/pom.xml', 'testing/pom.xml', 'wrapper/pom.xml',
                                 'render-docx/pom.xml', 'render-pptx/pom.xml', 'templates/pom.xml')
    if ($DryRun) {
        Write-Host "    [DRY RUN] $mvnw -B -ntp -DskipTests install -pl :graph-compose-core" -ForegroundColor Yellow
        foreach ($modulePom in $exampleSnapshotSiblings) {
            Write-Host "    [DRY RUN] $mvnw -B -ntp -DskipTests install -f $modulePom" -ForegroundColor Yellow
        }
        Write-Host "    [DRY RUN] $mvnw -B -ntp -f examples/pom.xml -DskipTests clean compile exec:java $generateProp" -ForegroundColor Yellow
        return
    }
    Push-Location $repoRoot
    try {
        # ShowcaseSync runs from the examples module, which depends on the
        # engine plus the bumped SNAPSHOT siblings render-docx and
        # graph-compose-testing. After Step 1 bumps the poms to the new release
        # version, those artifacts are not yet in the local m2 cache — only the
        # previous release is — so exec:java fails dependency resolution with
        # "Could not find artifact ...:jar:<new-version>". Install the engine and
        # each sibling first so the examples module can resolve them. Bug
        # surfaced during v1.6.5 cut: Step 4 aborted with exit 1; we had to
        # install by hand and resume manually.
        Write-Host "    > $mvnw -B -ntp -DskipTests install -pl :graph-compose-core" -ForegroundColor DarkGray
        & $mvnw -B -ntp -DskipTests install -pl :graph-compose-core 2>&1 | ForEach-Object {
            if ($_ -match 'BUILD SUCCESS|BUILD FAILURE|ERROR') {
                Write-Host "    $_" -ForegroundColor DarkGray
            }
        }
        if ($LASTEXITCODE -ne 0) {
            throw "Install root artifact failed (exit $LASTEXITCODE)"
        }
        foreach ($modulePom in $exampleSnapshotSiblings) {
            Write-Host "    > $mvnw -B -ntp -DskipTests install -f $modulePom" -ForegroundColor DarkGray
            & $mvnw -B -ntp -DskipTests install -f $modulePom 2>&1 | ForEach-Object {
                if ($_ -match 'BUILD SUCCESS|BUILD FAILURE|ERROR') {
                    Write-Host "    $_" -ForegroundColor DarkGray
                }
            }
            if ($LASTEXITCODE -ne 0) {
                throw "Install $modulePom failed (exit $LASTEXITCODE)"
            }
        }
        # Regenerate the catalogue before syncing it. ShowcaseSync only COPIES what is
        # already in examples/target/generated-pdfs, so without this the published site
        # is whatever happens to be sitting in the maintainer's target directory from
        # earlier commands — and on a clean checkout there is nothing there at all.
        # `clean` is the point: it drops artifacts left by tests or by examples that
        # have since been renamed or deleted, so the published tree is a function of
        # the tag rather than of shell history. This runs after Step 1 bumped the poms
        # and Step 3 rewrote GH_BASE, so version-stamped renders carry the new version.
        Write-Host "    > $mvnw -B -ntp -f examples/pom.xml -DskipTests clean compile exec:java $generateProp" -ForegroundColor DarkGray
        & $mvnw -B -ntp -f examples/pom.xml -DskipTests clean compile exec:java $generateProp 2>&1 | ForEach-Object {
            if ($_ -match 'BUILD SUCCESS|BUILD FAILURE|ERROR') {
                Write-Host "    $_" -ForegroundColor DarkGray
            }
        }
        if ($LASTEXITCODE -ne 0) {
            throw "GenerateAllExamples failed (exit $LASTEXITCODE)"
        }
    } finally {
        Pop-Location
    }
}

function Sync-ShowcaseSite {
    # Copies the generated catalogue into web/showcase and writes web/examples.json.
    # Reads the tree Build-ExampleCatalogue leaves behind — call it first.
    $execProp = '"-Dexec.mainClass=com.demcha.examples.support.ShowcaseSync"'
    if ($DryRun) {
        Write-Host "    [DRY RUN] $mvnw -B -ntp -f examples/pom.xml -DskipTests compile exec:java $execProp" -ForegroundColor Yellow
        return
    }
    Push-Location $repoRoot
    try {
        # `compile` before exec:java is REQUIRED: Step 3 rewrote ShowcaseMetadata.GH_BASE
        # to /blob/<tag>, and exec:java runs the COMPILED class. Without recompiling it here,
        # ShowcaseSync would emit examples.json with the previous release's "View Code" links
        # (the drift that shipped a 2.0 site still linking /blob/v1.9.0). Mirrors
        # Render-ReadmeBanner, which recompiles for the same filtered-source reason.
        & $mvnw -B -ntp -f examples/pom.xml -DskipTests compile exec:java $execProp 2>&1 | ForEach-Object {
            if ($_ -match 'Synced|Wrote manifest|BUILD SUCCESS|BUILD FAILURE|ERROR') {
                Write-Host "    $_" -ForegroundColor DarkGray
            }
        }
        if ($LASTEXITCODE -ne 0) {
            throw "ShowcaseSync failed (exit $LASTEXITCODE)"
        }
    } finally {
        Pop-Location
    }
}

function Run-ShowcaseSync {
    # The pair, for the post-release pass: it regenerates the site with branch links
    # and deliberately leaves the committed previews alone — those belong to the tag.
    Build-ExampleCatalogue
    Sync-ShowcaseSite
}

function Restore-CommittedShowcase {
    # "Leaves the committed previews alone" was the intent and not the effect: Sync-ShowcaseSite
    # mirrors examples/target/generated-pdfs over web/showcase, so the post-release pass rewrote
    # every preview it then did not commit, and nothing put them back. Each release therefore
    # ended with its documented last step leaving ~125 modified files in the tree - exactly the
    # signal the runbook reads as a bumped-but-unstaged file. On v2.4.1 all 125 were compared
    # against the tagged renders: the 117 PDFs differed only in the two /ID values of the
    # trailer, and the 8 PPTX are archives whose every entry matched on CRC32 and size and
    # differed only in packaging timestamps. Nothing of substance, and none of it this pass’s
    # to commit, so it is put back. Only tracked files are restored, so a preview for an example
    # that has arrived since the tag and is not committed yet survives untouched.
    $changed = @(git diff --name-only -- web/showcase)
    if (-not $changed) {
        Note 'web/showcase: the sync left the committed previews as they were'
        return
    }
    if ($DryRun) {
        Write-Host "    [DRY RUN] git checkout -- web/showcase ($($changed.Count) file(s))" -ForegroundColor Yellow
        return
    }
    # Quoted: a bare -- is consumed by PowerShell's own binder and never reaches git (see Invoke-Git).
    Invoke-Git checkout '--' web/showcase
    Note "restored $($changed.Count) committed showcase file(s) the sync re-rendered"
}

function Refresh-CommittedPreviews {
    # Copies the freshly generated catalogue over the previews the repository
    # commits under assets/readme/examples. README and the showcase site read
    # those files rather than rendering anything, and until CommittedAssetDriftTest
    # arrived nothing held them to the code: they drifted release by release, and
    # a deck went two of them without the bold weights its styles asked for.
    #
    # Which previews are published is the folder itself — every file already there
    # gets its counterpart, and nothing new is added. That is the same set the
    # drift gate compares, so the refresh and the check cannot disagree about what
    # is published.
    #
    # Runs on every cut, -SkipShowcase or not: that flag is about the published
    # site under web/, while these files ship in the repository. It must also run
    # BEFORE Step 5, since `mvnw verify` is where the drift gate would otherwise
    # fail the release on previews this step exists to refresh.
    $previews = Join-Path $repoRoot 'assets/readme/examples'
    $generated = Join-Path $repoRoot 'examples/target/generated-pdfs'
    if (-not (Test-Path $previews)) {
        Note "no committed previews at $previews — nothing to refresh"
        return
    }
    if (-not $DryRun -and -not (Test-Path $generated)) {
        throw "Refresh-CommittedPreviews: $generated is missing — the catalogue must be generated first."
    }

    $committed = Get-ChildItem -Path $previews -File
    if ($DryRun) {
        Write-Host "    [DRY RUN] refresh $($committed.Count) committed previews from $generated" -ForegroundColor Yellow
        return
    }

    # The committed folder is flat, so a name is the whole address. Two rendered
    # documents sharing one would leave whichever the walk reached first deciding what
    # a preview gets refreshed from — the same silence CommittedAssetDriftTest refuses,
    # and the reason to refuse it here too: with -SkipVerify that gate never runs, and
    # the wrong document would be committed under the right name.
    $rendered = @{}
    foreach ($file in Get-ChildItem -Path $generated -File -Recurse) {
        if ($rendered.ContainsKey($file.Name)) {
            throw ("Refresh-CommittedPreviews: two rendered documents share the name " +
                   "$($file.Name) ($($rendered[$file.Name]) and $($file.FullName)).")
        }
        $rendered[$file.Name] = $file.FullName
    }

    $missing = @()
    foreach ($file in $committed) {
        if ($rendered.ContainsKey($file.Name)) {
            Copy-Item -Path $rendered[$file.Name] -Destination $file.FullName -Force
        } else {
            $missing += $file.Name
        }
    }
    if ($missing.Count -gt 0) {
        # A committed preview no example renders cannot be refreshed, and the drift
        # gate fails on it a step later. Say so here, where the name is still known.
        throw "Refresh-CommittedPreviews: nothing renders $($missing -join ', ')."
    }
    Note "previews: $($committed.Count) refreshed from the catalogue"
}

function Render-ReadmeBanner {
    # Re-renders assets/readme/repository_showcase_render.png — page one of the Maven
    # Central banner (MavenBannerPptxExample) — so the hero's version pill carries the
    # just-bumped ${project.version} (read from the filtered banner.properties). The
    # `compile` is REQUIRED: banner.properties is filtered at examples-compile time, so
    # the examples module must be recompiled AFTER the Step-1 version bump — otherwise
    # the banner would carry the previous release version. Runs after
    # Build-ExampleCatalogue, which already installed the bumped root artifact into the
    # local m2 cache so the examples module resolves it.
    Write-Host "  > Re-render the version-stamped README hero banner" -ForegroundColor Cyan
    $banner = Join-Path $repoRoot 'assets/readme/repository_showcase_render.png'
    $execProp = '"-Dexec.mainClass=com.demcha.examples.support.ReadmeHeroRenderer"'
    $execArgs = "`"-Dexec.args=$banner`""
    if ($DryRun) {
        Write-Host "    [DRY RUN] $mvnw -f examples/pom.xml -DskipTests compile exec:java $execProp $execArgs" -ForegroundColor Yellow
        return
    }
    Push-Location $repoRoot
    try {
        & $mvnw -B -ntp -f examples/pom.xml -DskipTests compile exec:java $execProp $execArgs 2>&1 | ForEach-Object {
            if ($_ -match 'Rendered README banner|BUILD SUCCESS|BUILD FAILURE|ERROR') {
                Write-Host "    $_" -ForegroundColor DarkGray
            }
        }
        if ($LASTEXITCODE -ne 0) {
            throw "README banner render failed (exit $LASTEXITCODE)"
        }
    } finally {
        Pop-Location
    }
    Note "banner: assets/readme/repository_showcase_render.png re-rendered"
}

# The knowledge commands a release must pass locally, before it mutates
# anything. One list, so the local gate and the tag-time gate in release.yml
# cannot drift apart: release.yml re-runs these independently after the tag,
# which stays and is the point — this list is what lets the local run predict
# it. The bundle verification is here because it used to run only at tag time,
# which is after the tag exists and so too late to stop a bad one.
$KnowledgeVerification = @(
    'node knowledge/tools/api-surface/extract-api.mjs --from-reactor',
    'node knowledge/tools/claims/check-claims.mjs --check',
    'node knowledge/tools/routing/check-routes.mjs',
    'node knowledge/tools/bundle/build-bundle.mjs --verify'
)

# The scripts those commands invoke, as repository-relative paths.
$KnowledgeTools = @(
    'knowledge/tools/api-surface/extract-api.mjs',
    'knowledge/tools/claims/check-claims.mjs',
    'knowledge/tools/routing/check-routes.mjs',
    'knowledge/tools/bundle/build-bundle.mjs'
)

# True when this tree ships a knowledge pack at all. The 1.x line has none.
function Test-KnowledgePackPresent {
    return Test-Path (Join-Path $repoRoot 'knowledge/tools/api-surface/extract-api.mjs')
}

function Assert-KnowledgeToolingAvailable {
    # Availability only — whether the tools exist, never whether the pack is
    # current; Update-KnowledgeSurfaces owns that.
    #
    # It throws rather than reporting, because the caller is a release. A
    # boolean here would let the cut carry on and rewrite thirteen poms, the
    # CHANGELOG, the ROADMAP, the README and ShowcaseMetadata, commit, tag and
    # push — and only then have release.yml refuse the tag it had already
    # published. A tag Maven Central has validated cannot be moved, so the
    # refusal has to happen before the first file changes.
    if (-not (Test-KnowledgePackPresent)) {
        Note "knowledge tooling: no pack in this tree, nothing to check"
        return
    }
    if (-not (Get-Command node -ErrorAction SilentlyContinue)) {
        throw "Node.js is required to regenerate and verify the knowledge pack before a release mutates anything. Install Node.js and retry."
    }
    $missing = $KnowledgeTools | Where-Object { -not (Test-Path (Join-Path $repoRoot $_)) }
    if ($missing) {
        throw "The knowledge pack is present but these required tools are missing: $($missing -join ', '). The release cannot verify what it is about to ship."
    }
    Note "knowledge tooling: Node.js and $($KnowledgeTools.Count) required tools available"
}

function Update-KnowledgeSurfaces {
    # Regenerates the tracked knowledge pack — knowledge/api/*.json|md plus
    # knowledge/manifest.json — from THIS tree's compiled classes, then holds the
    # claims index and the routing table to it, the same three commands the
    # tag-time gate in release.yml and the develop CI job run. The surfaces
    # embed the reactor version (extract-api reads it from the root pom.xml), so
    # every version bump this script performs makes them stale in the very
    # commit that ships the bump. The 2.3.0 cycle paid for that twice: the
    # release bump left them naming the -SNAPSHOT (the tag-time --check would
    # have refused the tag; the cut was finished with -SkipPush, a manual regen
    # and an amend), and the -PostReleaseOnly bump left them naming the release,
    # which kept develop's "Knowledge pack — API surface is current" job red
    # until a follow-up commit regenerated them. So the regen runs between the
    # bump and its commit, in BOTH modes.
    #
    # The claims / routing checks run as gates for the same reason the tag runs
    # them: the pack ships as one unit, and a claim naming API no surface has,
    # or a route whose anchor no longer resolves, would ride the commit
    # unchallenged. (check-routes has no --check flag — routes have no
    # generated counterpart, so validating them IS the check.)
    #
    # Callers guarantee the classes exist: a release cut arrives here after
    # Step 5's clean verify built the reactor (and under -SkipVerify, Step 4's
    # catalogue build already installed every module the extractor reads);
    # -PostReleaseOnly arrives after its Step 2 installed the train, and the
    # bump between touched only poms. If the tree is not built after all,
    # extract-api refuses with the exact mvnw command to run — a loud stop,
    # never a silently stale commit.
    if (-not (Test-KnowledgePackPresent)) {
        Note "skip (no knowledge/ pack in this tree)"
        return
    }
    # Defence in depth. Step 0 already refused a release whose tooling is
    # missing, so reaching here without Node means something called this
    # directly — and a knowledge step that cannot run must say so rather than
    # hand back a tree whose surfaces still name the previous version.
    Assert-KnowledgeToolingAvailable
    foreach ($command in $KnowledgeVerification) {
        Run $command
    }
}

# ============================================================
# Mode: -PostReleaseOnly
# ============================================================
if ($PostReleaseOnly) {
    Push-Location $repoRoot
    try {
        Step 0 "Pre-flight checks"
        # Same branch / clean-tree / origin-sync gate as a real cut: -PostReleaseOnly
        # also commits and pushes to $Branch, so it must not run from the wrong branch,
        # over a dirty tree, or out of sync with origin.
        Assert-BranchPreflight $Branch

        # And the knowledge pipeline has to be able to run before this mode
        # bumps the train and commits: it regenerates the surfaces between the
        # bump and the commit, so tooling it does not have is a refusal, not a
        # warning carried into a pushed commit.
        Assert-KnowledgeToolingAvailable

        # The released version is whatever the train poms currently carry (a cut leaves
        # them at the release version). Open the next patch development line from it. The
        # 2.0 module layout keeps the engine version in core/pom.xml; the legacy 1.x tree
        # has no core/ and retired post-release bumping, so read defensively and skip the
        # bump when it is absent (the showcase flip below still runs).
        $nextSnapshot = $null
        $corePom = Join-Path $repoRoot 'core/pom.xml'
        if (Test-Path $corePom) {
            $currentVersion = [regex]::Match((Get-Content $corePom -Raw), '<version>([\w\.\-]+)</version>').Groups[1].Value
            $nextSnapshot = Get-NextSnapshotVersion $currentVersion
        }

        Step 1 "Switch ShowcaseMetadata GH_BASE back to /blob/$Branch"
        $showcaseChanged = Update-ShowcaseGhBase $Branch
        if ($showcaseChanged -or $DryRun) {
            Step 2 "Regenerate web/examples.json with $Branch links"
            Run-ShowcaseSync
            # The pages are generated from that manifest, so the flip back to /blob/<branch>
            # has to reach them too — otherwise develop carries a page built from the tag's
            # catalogue and the site's own drift check fails on the next push.
            Build-ShowcaseSite
            # The sync re-rendered and re-mirrored every preview on its way to the manifest.
            # This pass commits none of them - they belong to the tag - so they are put back
            # rather than left behind as churn.
            Restore-CommittedShowcase
        } else {
            Note "GH_BASE already points to $Branch."
        }

        # Post-release version bump: move the train off the release version onto the
        # next patch -SNAPSHOT so develop builds are distinguishable from the release
        # AND the japicmp gate (baseline = the release) actually compares (it short-
        # circuits when the working version equals the baseline). The README / showcase
        # INSTALL SNIPPETS are deliberately NOT touched here: they keep advertising the
        # version actually on Maven Central, which VersionConsistencyGuardTest requires
        # during a -SNAPSHOT cycle. cut-release rewrites the snippets to the new version
        # at the NEXT release commit. Idempotent: if the poms are already on a -SNAPSHOT,
        # Get-NextSnapshotVersion returns $null and the bump is skipped.
        # Before any pom moves: prove THIS tree can regenerate the surfaces the
        # bump is about to invalidate. Step 2 builds the train only when the
        # showcase actually flipped, so on a re-run — or after a -SkipShowcase
        # cut plus a clean — Step 3c would otherwise be the first to notice the
        # missing classes, throwing with 13 poms already rewritten and the
        # clean-tree preflight blocking the retry. extract-api --check is the
        # probe: it fails when the reactor slice is not built AND when the
        # classes on disk no longer reproduce the committed surfaces (stale
        # build), and it writes nothing. Skipped under the same conditions
        # Update-KnowledgeSurfaces skips, so the probe and the regen agree.
        # Step 0 has already refused a tree whose tooling is missing, so the
        # only thing left to ask is whether this tree ships a pack at all.
        if ($nextSnapshot -and (Test-KnowledgePackPresent)) {
            Step "2b" "Pre-bump gate: this tree can regenerate the knowledge surfaces"
            Run "node knowledge/tools/api-surface/extract-api.mjs --from-reactor --check"
        }

        $bumpedPoms = @()
        $japicmpMoved = $false
        if ($nextSnapshot) {
            Step 3 "Open the next development line: bump train poms to $nextSnapshot"
            foreach ($pom in @('core/pom.xml', 'pom.xml', 'examples/pom.xml', 'benchmarks/pom.xml',
                    'qa/pom.xml', 'coverage/pom.xml', 'render-pdf/pom.xml', 'render-docx/pom.xml',
                    'render-pptx/pom.xml', 'templates/pom.xml', 'testing/pom.xml', 'wrapper/pom.xml', 'bundle/pom.xml')) {
                if (Test-Path (Join-Path $repoRoot $pom)) {
                    Update-PomVersion (Join-Path $repoRoot $pom) $nextSnapshot
                    $bumpedPoms += $pom
                }
            }

            # The release just cut is now the newest published one, so it becomes the
            # japicmp previous-release baseline for the cycle that opens here. Only a
            # pom that carries the pin is touched (every gated pom but render-docx's).
            Step "3a" "Move the japicmp previous-release baseline to $currentVersion"
            foreach ($pom in @('core/pom.xml', 'templates/pom.xml', 'render-pdf/pom.xml', 'testing/pom.xml')) {
                $japicmpPom = Join-Path $repoRoot $pom
                $movedPrevious = Update-JapicmpPreviousBaseline $japicmpPom $currentVersion
                # An X.0.0 release also ends the bootstrap: floor onto itself, break switch on.
                $openedMajor = Update-JapicmpMajorBaseline $japicmpPom $currentVersion
                if ($movedPrevious -or $openedMajor) {
                    $japicmpMoved = $true
                    if ($bumpedPoms -notcontains $pom) { $bumpedPoms += $pom }
                }
            }
        } else {
            # The same condition governs the japicmp previous-release pin: it may only
            # move onto a final X.Y.Z, never onto a -SNAPSHOT or an -rc, since neither is
            # on Central for the gate to resolve.
            Step 3 "Skipped SNAPSHOT bump and japicmp baseline move (no core/pom.xml, or the current version is not a final X.Y.Z release)"
        }

        # Validate the bump BEFORE committing or pushing: a reactor `validate` resolves
        # every module at the new SNAPSHOT (catches an inconsistent bump / unresolvable
        # parent), and VersionConsistencyGuardTest confirms the poms stay in lockstep and
        # the install snippets still advertise the published release (the -SNAPSHOT-cycle
        # rule). Only runs when poms were actually bumped.
        if ($bumpedPoms.Count -gt 0) {
            Step "3b" "Validate the bump (mvnw validate + VersionConsistencyGuardTest)"
            # Pass args as SPLATTED arrays, never inline: the call operator `&` re-tokenizes
            # an inline unquoted arg with a dot (e.g. -Djacoco.skip=true splits into
            # `-Djacoco` and `.skip=true`), which Maven then reads as a bogus phase. Array
            # elements are passed literally (same pattern the japicmp gate uses).
            $validateArgs = @('-B', '-ntp', 'validate')
            $guardArgs = @('-B', '-ntp', 'test', '-Dtest=VersionConsistencyGuardTest', '-pl', ':graph-compose-core', '-Djacoco.skip=true')
            if ($DryRun) {
                Write-Host "    [DRY RUN] $mvnw $($validateArgs -join ' ')" -ForegroundColor Yellow
                Write-Host "    [DRY RUN] $mvnw $($guardArgs -join ' ')" -ForegroundColor Yellow
            } else {
                & $mvnw @validateArgs 2>&1 | ForEach-Object {
                    if ($_ -match 'BUILD SUCCESS|BUILD FAILURE|ERROR') { Write-Host "    $_" -ForegroundColor DarkGray }
                }
                if ($LASTEXITCODE -ne 0) { throw "mvnw validate failed after the SNAPSHOT bump." }
                & $mvnw @guardArgs 2>&1 | ForEach-Object {
                    if ($_ -match 'Tests run:|BUILD SUCCESS|BUILD FAILURE|ERROR') { Write-Host "    $_" -ForegroundColor DarkGray }
                }
                if ($LASTEXITCODE -ne 0) { throw "VersionConsistencyGuardTest failed after the SNAPSHOT bump." }
                Note "bump validated: reactor resolves + version guard green OK"
            }
        }

        # The bump moved the version the knowledge surfaces embed, so regenerate
        # and gate them before the commit that ships it — otherwise develop's
        # knowledge gate goes red on surfaces still naming the release version.
        # The classes the extractor reads are guaranteed: either Step 2's
        # catalogue build just compiled the train, or the Step 2b probe proved
        # the tree could already reproduce the surfaces — and the bump between
        # touched only poms.
        if ($bumpedPoms.Count -gt 0) {
            Step "3c" "Regenerate the knowledge pack surfaces at $nextSnapshot"
            Update-KnowledgeSurfaces
        }

        # Commit whatever changed: the bumped poms + regenerated knowledge
        # surfaces, and/or the restored showcase files.
        $filesToCommit = @()
        $pagePathspecs = @()
        if ($showcaseChanged -or $DryRun) {
            $filesToCommit += @($showcaseMetadata, 'web/examples.json', 'web/index.html', 'web/sitemap.xml')
            # Held apart from the list above for the same reason the release commit holds them
            # apart: these carry :(exclude)web/showcase, and an exclude reaches every path in
            # its `add`. Nothing in this pass's list stands under the showcase today, so the
            # exclusion cancels nothing - but one path added there later would be dropped in
            # silence, which is how the release commit lost its 133.
            $pagePathspecs = @(Get-GeneratedPagePathspecs)
        }
        $filesToCommit += $bumpedPoms
        # The surfaces Step 3c regenerated at the new SNAPSHOT ride in the same
        # commit as the bump they track — left behind, they are the follow-up
        # commit the develop CI gate had to wait for on the 2.3.0 cycle. When
        # this tree has no knowledge pack, the directory is unchanged and the
        # add stages nothing.
        if ($bumpedPoms.Count -gt 0 -and (Test-Path (Join-Path $repoRoot 'knowledge'))) {
            $filesToCommit += 'knowledge'
        }
        if ($filesToCommit.Count -gt 0 -or $pagePathspecs.Count -gt 0) {
            $parts = @()
            if ($bumpedPoms.Count -gt 0) { $parts += "open $nextSnapshot" }
            if ($japicmpMoved) { $parts += "japicmp previous baseline $currentVersion" }
            if ($showcaseChanged -or $DryRun) { $parts += "restore /blob/$Branch showcase links" }
            $msg = "chore(release): " + ($parts -join ' + ')
            Step 4 "Commit"
            if ($DryRun) {
                Write-Host "    [DRY RUN] git add $($filesToCommit -join ' ')" -ForegroundColor Yellow
                if ($pagePathspecs.Count) {
                    Write-Host "    [DRY RUN] git add $($pagePathspecs -join ' ')" -ForegroundColor Yellow
                }
                Write-Host "    [DRY RUN] git commit -m `"$msg`"" -ForegroundColor Yellow
            } else {
                if ($filesToCommit.Count) { Invoke-Git add @filesToCommit }
                if ($pagePathspecs.Count) { Invoke-Git add @pagePathspecs }
                Invoke-Git commit -m $msg
                Note "commit: $msg"
            }
            Step 5 "Push $Branch"
            if ($DryRun) {
                Write-Host "    [DRY RUN] git push origin $Branch" -ForegroundColor Yellow
            } else {
                Invoke-Git push origin $Branch
            }
        } else {
            Note "Nothing to do (showcase already on /blob/$Branch and version already a SNAPSHOT)."
        }
    } finally {
        Pop-Location
    }
    Write-Host ""
    Write-Host "Done. $Branch is on the next development line with linkable View Code buttons." -ForegroundColor Green
    return
}

# ============================================================
# Mode: full release cut
# ============================================================
Push-Location $repoRoot
try {
    $tag = "v$Version"
    # Only X.Y.Z (final) and X.Y.Z-{rc|alpha|beta}.N (pre-release) are supported. Reject
    # anything else up front, so an unrecognised suffix (e.g. 2.1.0-preview.1) cannot
    # silently fall into the pre-release path.
    if ($Version -notmatch '^\d+\.\d+\.\d+(-(rc|alpha|beta)\.\d+)?$') {
        throw "Unsupported version '$Version'. Use X.Y.Z (final) or X.Y.Z-{rc|alpha|beta}.N (pre-release)."
    }
    # A FINAL release is X.Y.Z with no suffix. Pre-releases (X.Y.Z-rc.N / -alpha / -beta)
    # ship only to the GitHub Release pre-release surface — publish.yml skips them for
    # Maven Central — so a pre-release cut must NOT touch the README 'Latest stable' block
    # or the Central install snippets: they keep advertising the last stable, on-Central
    # version. The poms still move to the pre-release version (the tag builds at it).
    $isFinalRelease = $Version -match '^\d+\.\d+\.\d+$'
    if (-not $isFinalRelease) {
        Note "pre-release ($Version): README 'Latest stable' + Central install snippets stay on the last stable version"
    }

    Step 0 "Pre-flight checks"

    # Branch / clean-tree / origin-sync gate (shared with -PostReleaseOnly).
    Assert-BranchPreflight $Branch

    # The knowledge pipeline has to be able to run at all, for the same reason
    # the roadmap check below sits here rather than at the edit it gates: the
    # first write is thirteen poms, and a condition knowable now must not be
    # discovered after a tag has been pushed.
    Assert-KnowledgeToolingAvailable

    # The roadmap has to be able to describe this release before anything is rewritten.
    # Deciding it here rather than at the edit in Step 1 is the whole point: by Step 1
    # every pom and README already carries the new version, so a refusal there hands the
    # maintainer a dirty tree for a condition that was knowable before the first write.
    # FINAL releases only, matching the rewrite it gates.
    if ($isFinalRelease) {
        Assert-RoadmapReadyForCut (Join-Path $repoRoot 'ROADMAP.md') $Version
    }

    # Tag doesn't already exist — locally or on origin?
    $existingTag = git tag -l $tag
    if ($existingTag) {
        throw "Tag $tag already exists locally. Bump version or delete the tag."
    }
    # Query origin with ls-remote, NOT `git fetch refs/tags/...`: fetch exits 128 for a
    # legitimately-absent tag (the normal pre-cut case), so its exit code cannot tell
    # "tag free" from "network broke". ls-remote returns empty for an absent tag and
    # fails only on a real network/auth error, so a broken connection can no longer be
    # mistaken for "tag is free".
    $remoteTag = git ls-remote --tags origin "refs/tags/$tag"
    if ($LASTEXITCODE -ne 0) {
        throw "Failed to query origin for tag $tag (git ls-remote). Cannot verify the tag is free."
    }
    if ($remoteTag) {
        throw "Tag $tag exists on origin. Bump version or delete the remote tag."
    }
    Note ("tag {0}: available OK" -f $tag)

    # The README release-status block is rewritten by Step 1 (Update-ReadmeReleaseStatus)
    # and verified after the mutation by Assert-ReleaseMetadata, so there is nothing to
    # demand of it here. What Step 0 still checks is that the block EXISTS in the shape
    # the rewrite expects — a renamed or reflowed blockquote would otherwise be skipped
    # in silence and ship `main` advertising the previous release, the v1.6.9 failure.
    if ($isFinalRelease) {
        $readmeRaw = Get-Content (Join-Path $repoRoot 'README.md') -Raw
        if ($readmeRaw -notmatch '\*\*Latest stable\*\*:\s*\[v[\w\.\-]+\]') {
            throw "README has no '**Latest stable**: [vX.Y.Z](...)' release-status line for the cut to rewrite."
        }
        Note "README release-status block present OK"
    }

    if ($isFinalRelease) {
        $step1Title = "Bump versions to $Version (poms + README install snippets)"
    } else {
        $step1Title = "Bump versions to $Version (poms only; snippets stay on last stable)"
    }
    Step 1 $step1Title
    # All ENGINE-LINE version sites must move together or
    # VersionConsistencyGuardTest fails the verify gate below: the standalone
    # the engine core/pom.xml (the published artifact), the root reactor
    # aggregator (pom.xml), the examples/benchmarks children whose inherited
    # <parent> version tracks the aggregator, and the standalone bundle
    # aggregate (graph-compose-bundle).
    # NOTE: graph-compose-fonts is deliberately absent — it carries an
    # INDEPENDENT version line (currently 1.1.0) and ships on its own fonts-v*
    # tag, so an engine release must never rewrite it. Its first <version> is
    # 1.1.0, not the engine version, so even a stray reactor bump would skip it.
    Update-PomVersion (Join-Path $repoRoot 'core/pom.xml') $Version
    Update-PomVersion (Join-Path $repoRoot 'pom.xml') $Version
    Update-PomVersion (Join-Path $repoRoot 'examples/pom.xml') $Version
    Update-PomVersion (Join-Path $repoRoot 'benchmarks/pom.xml') $Version
    # graph-compose-qa / graph-compose-coverage are aggregator children too. They
    # inherit their version, but the inherited <parent><version> is a literal that
    # must track the root: skipping them leaves graph-compose-build unresolvable in a
    # clean reactor build (no local m2 cache), which breaks the release.yml /
    # publish.yml verify on the tag even though a warm local build passes.
    Update-PomVersion (Join-Path $repoRoot 'qa/pom.xml') $Version
    Update-PomVersion (Join-Path $repoRoot 'coverage/pom.xml') $Version
    # render-pdf / render-docx / render-pptx track the engine line (lockstep): each
    # <version> bumps here and its graph-compose-core dep is ${project.version}
    # (follows automatically).
    Update-PomVersion (Join-Path $repoRoot 'render-pdf/pom.xml') $Version
    Update-PomVersion (Join-Path $repoRoot 'render-docx/pom.xml') $Version
    Update-PomVersion (Join-Path $repoRoot 'render-pptx/pom.xml') $Version
    # graph-compose-templates tracks the engine line (lockstep): its <version> bumps
    # here and its graph-compose-core dep is ${project.version} (follows automatically).
    Update-PomVersion (Join-Path $repoRoot 'templates/pom.xml') $Version
    # graph-compose-testing tracks the engine line (lockstep): its <version>
    # bumps here and its graph-compose dep is ${project.version} (follows
    # automatically).
    Update-PomVersion (Join-Path $repoRoot 'testing/pom.xml') $Version
    # graph-compose (the graph-compose compat wrapper (wrapper/)) tracks the engine line lockstep;
    # its graph-compose-core dep is ${project.version} (follows automatically).
    Update-PomVersion (Join-Path $repoRoot 'wrapper/pom.xml') $Version
    # Bundle tracks the engine line: its project <version> bumps here; its
    # graph-compose dep is ${project.version} (follows automatically) and its
    # graph-compose-fonts dep is ${graphcompose.fonts.version} (stays pinned —
    # the bump regex does not touch the $-prefixed property reference).
    Update-PomVersion (Join-Path $repoRoot 'bundle/pom.xml') $Version
    # Maven Central install snippets — FINAL releases only. A pre-release never lands on
    # Central (publish.yml skips hyphenated tags), so rewriting these to the pre-release
    # version would advertise a coordinate that 404s for any user who copies it; leave
    # them on the last stable, published version. VersionConsistencyGuardTest accepts the
    # latest published release for a non-final (SNAPSHOT or pre-release) working version.
    if ($isFinalRelease) {
        Update-ReadmeInstallVersion (Join-Path $repoRoot 'README.md') $Version
        Update-ReadmeReleaseStatus (Join-Path $repoRoot 'README.md') $Version
        Update-RoadmapCurrentStable (Join-Path $repoRoot 'ROADMAP.md') $Version
        # Per-module README install snippets (train modules only — fonts/emoji pin
        # their own independent versions).
        foreach ($moduleReadme in @('core/README.md', 'render-pdf/README.md', 'render-docx/README.md',
                'render-pptx/README.md', 'templates/README.md', 'testing/README.md',
                'wrapper/README.md', 'bundle/README.md')) {
            Update-ModuleReadmeInstallVersion (Join-Path $repoRoot $moduleReadme) $Version
        }
        # Documentation pages that carry a copy-paste install snippet for a train
        # artifact. Same bumper as the module READMEs — the snippet names a train
        # coordinate, so it moves with the release or a reader who opened the page
        # because something already broke is handed the previous minor. Historical
        # pages (docs/migration, docs/roadmaps, docs/archive) pin an old version on
        # purpose and are never listed here; VersionConsistencyGuardTest excludes
        # them by the same rule.
        foreach ($docPage in @('docs/troubleshooting.md')) {
            Update-ModuleReadmeInstallVersion (Join-Path $repoRoot $docPage) $Version
        }
        Update-SiteReleaseData (Join-Path $repoRoot 'web-src/data/release.json') $Version
        # The page is REBUILT in Step 4d, not here: it is generated from web/examples.json too,
        # and Step 4c regenerates that. Building now would render the page from the catalogue the
        # cut is about to replace, and ship an index missing whatever 4c added.
        # The smoke harness's default version must follow the release, or the
        # post-release run silently re-verifies the previous one.
        Update-ReleaseSmokeDefaultVersion $repoRoot $Version
    } else {
        Note "pre-release: skipped README / module-README / web install-snippet bumps (stay on last stable)"
    }
    # The Next.js site/ and the docs->site/public mirror were retired when the static
    # showcase moved to web/ (deployed directly via .github/workflows/deploy-web.yml).
    # Only web/ is version-bumped now.

    Step 2 "Update CHANGELOG date for v$Version"
    $changelog = Join-Path $repoRoot 'CHANGELOG.md'
    if (Test-Path $changelog) {
        $today = (Get-Date -Format 'yyyy-MM-dd')
        $content = Get-Content $changelog -Raw
        $regex = [regex]"## v$([regex]::Escape($Version)) — Planned"
        $newHeader = "## v$Version — $today"
        $newContent = $regex.Replace($content, $newHeader, 1)
        if ($content -ne $newContent) {
            if ($DryRun) {
                Write-Host "    [DRY RUN] CHANGELOG.md: 'v$Version — Planned' -> 'v$Version — $today'" -ForegroundColor Yellow
            } else {
                [System.IO.File]::WriteAllText($changelog, $newContent)
                Note "CHANGELOG: v$Version — $today"
            }
        } else {
            Note "CHANGELOG: no '## v$Version — Planned' header found. Skipping (already dated?)."
        }
    }

    Step "2b" "Validate release metadata (fast pre-tag gate)"
    # Runs in milliseconds, before the showcase regen / verify / commit / tag, so a
    # misconfigured release fails immediately. Validates the metadata cut-release just
    # mutated in Steps 1-2 (CHANGELOG date, install snippet, train pom versions). In
    # -DryRun those mutations were only previewed (files still at the pre-cut state), so
    # the assertion is deferred to the real cut. (The README 'Latest stable' block was
    # already validated in Step 0, before any mutation.)
    if ($DryRun) {
        Note "[DRY RUN] train pom versions (+ CHANGELOG date & install snippet for a final release) are validated on the real cut"
    } else {
        Assert-ReleaseMetadata $Version $isFinalRelease
    }

    if (-not $SkipShowcase) {
        Step 3 "Switch ShowcaseMetadata GH_BASE to /blob/$tag"
        Update-ShowcaseGhBase $tag | Out-Null
    } else {
        Step 3 "Skipped showcase GH_BASE flip (-SkipShowcase)"
    }

    # The catalogue is built either way: the site is copied out of it, and so are the
    # previews. -SkipShowcase is about the published tree under web/, not about this.
    Step 4 "Build the example catalogue at $Version"
    Build-ExampleCatalogue

    # The README assets follow the tag, so only a final cut moves them. On a
    # pre-release the version they would carry is the qualifier-stripped one — a
    # release that does not exist yet — so they stay on the last published version
    # along with the property that records it.
    #
    # -SkipShowcase does not skip this: these files ship in the repository, and a
    # preview left at the previous release is what CommittedAssetDriftTest fails the
    # next build on. It has to happen before Step 5, which is where that gate runs.
    if ($isFinalRelease) {
        Step "4b" "Re-render the README assets at $Version"
        Update-AssetVersion (Join-Path $repoRoot 'examples/pom.xml') $Version
        Refresh-CommittedPreviews
        Render-ReadmeBanner
    } else {
        Step "4b" "Skipped the README assets (pre-release cut: they stay on the last published version)"
    }

    if (-not $SkipShowcase) {
        Step "4c" "Regenerate web/examples.json with $tag links"
        Sync-ShowcaseSite
    } else {
        Step "4c" "Skipped web/showcase sync (-SkipShowcase)"
    }

    # After 4c either way: the version data moved in Step 1, and that alone is a reason to
    # rebuild even when the sync was skipped. Before Step 5, so the verify gate's site guards
    # read the pages this release actually publishes.
    Step "4d" "Rebuild the site's pages from web-src/"
    Build-ShowcaseSite

    if (-not $SkipVerify) {
        Step 5 "Run mvnw clean verify (sanity check)"
        # The whole train ships on the tag, so verify the whole reactor. The 2.0
        # core/ layout builds every module from the root; the older 1.x layout
        # scopes to the engine at the root (-pl .). Detect by core/pom.xml.
        $verifyArgs = if (Test-Path (Join-Path $repoRoot 'core/pom.xml')) {
            @('-B','-ntp','clean','verify')
        } else {
            @('-B','-ntp','clean','verify','-pl','.')
        }
        if ($DryRun) {
            Write-Host "    [DRY RUN] $mvnw $($verifyArgs -join ' ')" -ForegroundColor Yellow
        } else {
            & $mvnw @verifyArgs 2>&1 | ForEach-Object {
                if ($_ -match 'Tests run:|BUILD SUCCESS|BUILD FAILURE|ERROR') {
                    Write-Host "    $_" -ForegroundColor DarkGray
                }
            }
            if ($LASTEXITCODE -ne 0) {
                throw "mvnw verify failed."
            }
            Note "mvnw clean verify: green"
        }
    } else {
        Step 5 "Skipped mvnw verify (-SkipVerify)"
    }

    if (-not $SkipVerify) {
        Step "5b" "Binary-compatibility gate (japicmp vs the published baselines)"
        # Confirm the graph-compose-core, graph-compose-templates,
        # graph-compose-render-pdf, graph-compose-render-docx and graph-compose-testing
        # public APIs stay binary-compatible with their japicmp baselines BEFORE the tag
        # is cut — independent of the PR-time CI japicmp job, which a direct-to-branch
        # push could bypass. One reactor run diffs all five; render-docx compiles
        # against the PDF backend built in the same run, and the engine's test jar
        # (a test-scope dependency of render-pdf, not built under maven.test.skip)
        # resolves from the local repository, where Step 4 installed it. 2.0 module
        # layout only (core/ present); the legacy 1.x
        # single-artifact tree has no such gate. Precondition: every baseline is
        # already on Central. While a major has no release of its own, the two-baseline
        # poms pin the previous major's releases (docs/api-stability.md, Opening a
        # major), so that holds on the X.0.0 cut as well. It does not make that cut
        # pass: the engine's two executions and render-docx's break the build on any
        # binary change, a decision the 3.0 cut still has to take for them.
        if (Test-Path (Join-Path $repoRoot 'core/pom.xml')) {
            $japicmpArgs = @('-B', '-ntp', '-P', 'japicmp', '-Dmaven.test.skip=true', '-Djacoco.skip=true', 'verify', '-pl', ':graph-compose-core,:graph-compose-templates,:graph-compose-render-pdf,:graph-compose-render-docx,:graph-compose-testing')
            # An execution that does not run writes no report and fails nothing, so every
            # execution the gate relies on must leave its report from THIS run.
            $japicmpReports = @('core/target/japicmp/japicmp-against-baseline.xml',
                'core/target/japicmp/japicmp-against-previous-release.xml',
                'templates/target/japicmp/japicmp-against-major-floor.xml',
                'templates/target/japicmp/japicmp-against-previous-release.xml',
                'render-pdf/target/japicmp/japicmp-against-major-floor.xml',
                'render-pdf/target/japicmp/japicmp-against-previous-release.xml',
                'render-docx/target/japicmp/japicmp-against-baseline.xml',
                'testing/target/japicmp/japicmp-against-major-floor.xml',
                'testing/target/japicmp/japicmp-against-previous-release.xml')
            # Step 4 installed the just-bumped version into the local repository, so a
            # baseline is dropped from there before the gate resolves it: the diff must
            # be against the release on Central, never against what this cut built.
            $corePomText = [System.IO.File]::ReadAllText((Join-Path $repoRoot 'core/pom.xml'))
            $templatesPomText = [System.IO.File]::ReadAllText((Join-Path $repoRoot 'templates/pom.xml'))
            $pdfPomText = [System.IO.File]::ReadAllText((Join-Path $repoRoot 'render-pdf/pom.xml'))
            $docxPomText = [System.IO.File]::ReadAllText((Join-Path $repoRoot 'render-docx/pom.xml'))
            $testingPomText = [System.IO.File]::ReadAllText((Join-Path $repoRoot 'testing/pom.xml'))
            $japicmpBaselines = @(
                'graph-compose-core/' + [regex]::Match($corePomText, '<japicmp\.baseline>([^<]+)<').Groups[1].Value,
                'graph-compose-core/' + [regex]::Match($corePomText, '<japicmp\.baseline\.previous>([^<]+)<').Groups[1].Value,
                'graph-compose-templates/' + [regex]::Match($templatesPomText, '<japicmp\.baseline\.floor>([^<]+)<').Groups[1].Value,
                'graph-compose-templates/' + [regex]::Match($templatesPomText, '<japicmp\.baseline\.previous>([^<]+)<').Groups[1].Value,
                'graph-compose-render-pdf/' + [regex]::Match($pdfPomText, '<japicmp\.baseline\.floor>([^<]+)<').Groups[1].Value,
                'graph-compose-render-pdf/' + [regex]::Match($pdfPomText, '<japicmp\.baseline\.previous>([^<]+)<').Groups[1].Value,
                'graph-compose-render-docx/' + [regex]::Match($docxPomText, '<japicmp\.baseline>([^<]+)<').Groups[1].Value,
                'graph-compose-testing/' + [regex]::Match($testingPomText, '<japicmp\.baseline\.floor>([^<]+)<').Groups[1].Value,
                'graph-compose-testing/' + [regex]::Match($testingPomText, '<japicmp\.baseline\.previous>([^<]+)<').Groups[1].Value)
            if ($DryRun) {
                Write-Host "    [DRY RUN] $mvnw $($japicmpArgs -join ' ')" -ForegroundColor Yellow
            } else {
                foreach ($report in $japicmpReports) {
                    Remove-Item -Force -ErrorAction SilentlyContinue (Join-Path $repoRoot $report)
                }
                foreach ($baseline in $japicmpBaselines) {
                    $cached = Join-Path $env:USERPROFILE ('.m2/repository/io/github/demchaav/' + $baseline)
                    Remove-Item -Recurse -Force -ErrorAction SilentlyContinue $cached
                }
                & $mvnw @japicmpArgs 2>&1 | ForEach-Object {
                    if ($_ -match 'BUILD SUCCESS|BUILD FAILURE|ERROR|incompatib') {
                        Write-Host "    $_" -ForegroundColor DarkGray
                    }
                }
                if ($LASTEXITCODE -ne 0) {
                    throw "japicmp gate failed: the tagged code breaks binary compatibility with the published baselines."
                }
                foreach ($report in $japicmpReports) {
                    if (-not (Test-Path (Join-Path $repoRoot $report))) {
                        throw "japicmp gate incomplete: $report is missing, so that execution did not run."
                    }
                }
                Note "japicmp: binary-compatible with the baselines OK"
            }
        } else {
            Note "japicmp gate skipped (1.x single-artifact layout)"
        }
    } else {
        Step "5b" "Skipped japicmp gate (-SkipVerify)"
    }

    # The knowledge surfaces embed the version Step 1 just moved, so they are
    # regenerated here — after the verify (re)built the classes they read — and
    # gated before anything is committed. Deliberately NOT skipped by
    # -SkipVerify: the surfaces must move with the version either way, and
    # Step 4's installs already compiled every module the extractor reads. Runs
    # for pre-releases too — the tag gate re-checks the pack at whatever
    # version the tagged poms carry.
    Step "5c" "Regenerate the knowledge pack surfaces at $Version"
    Update-KnowledgeSurfaces

    Step 6 "Commit release"
    $commitMsg = "Release v$Version"
    $commitFiles = @(Get-ReleaseCommitPathspecs $isFinalRelease $SkipShowcase)
    # The documentation page and the document pages name the release too — in their guide links
    # and their coordinates — so they ride with the page and the data above, a page per card
    # included, and any page the rebuild deleted. They stage through an `add` of their own,
    # because their list carries :(exclude)web/showcase and git applies an exclude to the
    # WHOLE invocation rather than to the pathspecs beside it. Listed in one `add` with the
    # showcase assets below, the exclude cancelled them: the first v2.4.1 cut committed none
    # of the 133 showcase files its own regeneration had just rewritten, and left them as
    # working-tree churn under a tag that was supposed to carry them.
    $pagePathspecs = @(Get-GeneratedPagePathspecs)
    if ($DryRun) {
        Write-Host "    [DRY RUN] git add $($commitFiles -join ' ')" -ForegroundColor Yellow
        if ($pagePathspecs.Count) {
            Write-Host "    [DRY RUN] git add $($pagePathspecs -join ' ')" -ForegroundColor Yellow
        }
        Write-Host "    [DRY RUN] git commit -m `"$commitMsg`"" -ForegroundColor Yellow
    } else {
        Invoke-Git add @commitFiles
        if ($pagePathspecs.Count) {
            Invoke-Git add @pagePathspecs
        }
        Invoke-Git commit -m $commitMsg
        Note "commit: $commitMsg"
    }

    Step 7 "Tag $tag"
    if ($DryRun) {
        Write-Host "    [DRY RUN] git tag -a $tag -m `"Release $tag`"" -ForegroundColor Yellow
    } else {
        Invoke-Git tag -a $tag -m "Release $tag"
        Note "tag: $tag"
    }

    if ($SkipPush) {
        Step 8 "Skipped push (-SkipPush). Run manually:"
        Write-Host "      git push origin $Branch" -ForegroundColor Cyan
        Write-Host "      git push origin $tag" -ForegroundColor Cyan
    } else {
        Step 8 "Push $Branch and tag"
        if ($DryRun) {
            Write-Host "    [DRY RUN] git push origin $Branch" -ForegroundColor Yellow
            Write-Host "    [DRY RUN] git push origin $tag" -ForegroundColor Yellow
        } else {
            Invoke-Git push origin $Branch
            Invoke-Git push origin $tag
            Note "pushed: $Branch + $tag"
        }
    }

    Write-Host ""
    Write-Host "Release $tag committed locally." -ForegroundColor Green
    Write-Host ""
    Write-Host "Next steps (manual):" -ForegroundColor Cyan
    Write-Host "  - The tag push runs release.yml (the GitHub Release, CHANGELOG section as body) and, for a final tag," -ForegroundColor Cyan
    Write-Host "    publish.yml (the whole train as ONE Maven Central deployment, stopped at VALIDATED)." -ForegroundColor Cyan
    if ($isFinalRelease) {
        Write-Host "  - Smoke the staged deployment: download the run's central-bundle-$tag-attempt-<N> artifact, unzip its" -ForegroundColor Cyan
        Write-Host "    central-bundle.zip and run: bash scripts/release-smoke/run.sh --staged-repo <dir>" -ForegroundColor Cyan
        Write-Host "  - Publish it once on central.sonatype.com (Deployments -> GraphCompose $tag -> Publish). Never re-run the deploy" -ForegroundColor Cyan
        Write-Host "    once its log shows a deploymentId." -ForegroundColor Cyan
        Write-Host "  - Verify the Maven Central publish resolved: mvn dependency:get -DgroupId=io.github.demchaav -DartifactId=graph-compose -Dversion=$Version" -ForegroundColor Cyan
        Write-Host "  - Smoke-test the PUBLISHED train once Central has indexed it: dispatch the Release Smoke" -ForegroundColor Cyan
        Write-Host "    workflow with version=$Version, or run: bash scripts/release-smoke/run.sh --version $Version" -ForegroundColor Cyan
    } else {
        Write-Host "  - Pre-release: NOT published to Maven Central (publish.yml skips hyphenated tags), so there" -ForegroundColor Cyan
        Write-Host "    is no Central verify or release-smoke; the GitHub Release ships as a pre-release only." -ForegroundColor Cyan
    }
    Write-Host "  - Merge $Branch into main on GitHub (fast-forward) so GitHub Pages picks up $tag." -ForegroundColor Cyan
    Write-Host "  - Open the next development line + restore showcase links: pwsh ./scripts/cut-release.ps1 -PostReleaseOnly -Branch $Branch" -ForegroundColor Cyan
} finally {
    Pop-Location
}
