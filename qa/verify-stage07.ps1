# Run after the two opt-in client runs, the class-logged GameTest, and a normal publish.
param([string]$EvidenceRoot = 'build')
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem
function Confirm-Check($Passed, $Description) {
    if (!$Passed) { throw $Description }
    "PASS $Description"
}
function Read-Entry($Archive, $Name) {
    $entry = $Archive.GetEntry($Name)
    if (!$entry) { throw "Missing entry $Name" }
    $reader = [IO.StreamReader]::new($entry.Open())
    try { $reader.ReadToEnd() } finally { $reader.Dispose() }
}
Push-Location (Join-Path $PSScriptRoot '..')
try {
    foreach ($project in 'GoShopping','FenestraUI') {
        $suite = @(Get-ChildItem "../$project/build/test-results/test" -Filter '*.xml' |
            ForEach-Object { ([xml](Get-Content -Raw $_.FullName)).testsuite })
        $count = ($suite | Measure-Object tests -Sum).Sum
        $bad = @($suite | Where-Object { [int]$_.errors -or [int]$_.failures -or [int]$_.skipped })
        Confirm-Check ($count -gt 0 -and !$bad.Count) "$project JUnit $count passed, zero failures, errors or skips"
    }
    $loads = Get-Content -Raw build/server-test/stage07-classes.log
    foreach ($class in 'com.fenestra.ui.FenestraUI','com.goshopping.Protocol$Request','com.goshopping.Protocol$Response','com.goshopping.Gateway') {
        Confirm-Check ($loads.Contains(" $class source:")) "Dedicated server loaded $class"
    }
    Confirm-Check ($loads -notmatch 'com\.goshopping\.(ShoppingClient|Storefront|AdminPages|PlayerPages|Sheet|Presentation|ClientCheck)') 'Dedicated server excluded the storefront and client entry'
    Confirm-Check ((Get-Content -Raw build/server-test/logs/latest.log) -match 'All 1 required tests passed') 'Required GameTest passed'
    foreach ($language in 'zh_cn','en_us') {
        $path = "$EvidenceRoot/stage07-$language/review"
        $lines = Get-Content "$path/results.txt"
        $last = $lines[-1]
        if ($language -eq 'zh_cn' -and $last -like 'RESTART PASS *') {
            $world = (Get-Content -Raw "$path/categories/world.txt").Trim()
            Confirm-Check ($last -eq "RESTART PASS $world" -and (Test-Path "$path/categories/restart.png")) 'Same world category persistence'
            $last = $lines[-6]
        }
        Confirm-Check ($last -eq 'COMPLETE') "$language completed"
        $passed = @($lines -match '^PASS ')
        $views = 'HOME SYSTEM BUYBACK MARKET REQUESTS MINE MANAGE DAILY INBOX HISTORY OVERVIEW SETTINGS OFFERS RECYCLING REWARDS REPORTS STORES LOTS TRUSTED BLOCKED HOLDS AUDIT NOTICES PLAYERS SHOP OWN SHOPS SALES CATEGORIES'.Split(' ')
        $seen = @{}
        foreach ($line in $lines) {
            if ($line -match '^\d+x\d+-g\d+-([A-Z]+) Rect') { $seen[$Matches[1]] = $true }
            if ($line -match '^PASS ') {
                foreach ($view in $views) { if (!$seen[$view]) { throw "Missing $view at $line" } }
                $seen = @{}
            }
        }
        Confirm-Check ($passed.Count -eq 72) "$language 29 routes at 72 scale and resolution combinations"
        Confirm-Check (@($lines -match '^Description help visible after ').Count -gt 0) "$language delayed tooltip"
        foreach ($op in 'MARKET','REQUESTS','OFFERS','BLOCKED') {
            Confirm-Check (Test-Path "$path/alignment/bulk-$op.png") "$language bulk $op"
        }
        foreach ($size in '1600x967','1600x920','2560x1440','800x405','640x360','3840x2160','3440x1440','854x480','1280x720','1920x1080','1024x768') {
            $rows = @($passed -like "PASS $size *")
            if (!$rows.Count -or $rows[0] -notmatch 'cap=(\d+)') { throw "No cap for $size" }
            $cap = [int]$Matches[1]
            $end = [Math]::Max(5,$cap)
            foreach ($scale in 0..$end) {
                $actual = if ($scale -eq 0) { $cap } else { $scale }
                if (@($rows -like "*requested=$scale effective=$actual.0 cap=$cap *").Count -ne 1) {
                    throw "Scale mismatch $language $size $scale"
                }
            }
            Confirm-Check ($rows.Count -eq $end+1) "$language $size Auto and 1-$end, client cap $cap"
        }
        Confirm-Check (@($lines -match 'mode=OFF.*capture=DISABLED').Count -gt 0 -and @($lines -match 'mode=AUTO.*capture=ACTIVE').Count -gt 0) "$language active capture and disabled fallback"
        foreach ($theme in 0..3) {
            if (!($lines -match "theme=$theme$")) { throw "Missing theme $theme" }
        }
        Confirm-Check (@(Get-ChildItem $path -Filter '*.png').Count -eq 158) "$language 158 PNGs, all four themes represented in the run"
    }
    foreach ($item in @(
        @{project='GoShopping';group='goshopping';mod='goshopping';version='1.0.0'},
        @{project='FenestraUI';group='fenestra';mod='fenestraui';version='1.3.1'}
    )) {
        $name = "$($item.mod)-neoforge"
        $base = "$name-$($item.version)"
        $repo = "../maven-repo/com/$($item.group)/$name/$($item.version)"
        foreach ($suffix in '.jar','-sources.jar','-javadoc.jar') {
            $hash = (Get-FileHash "../$($item.project)/build/libs/$base$suffix").Hash
            Confirm-Check ($hash -eq (Get-FileHash "$repo/$base$suffix").Hash) "$base$suffix SHA256 $hash"
        }
        $jar = [IO.Compression.ZipFile]::OpenRead((Resolve-Path "$repo/$base.jar"))
        try {
            $metadata = Read-Entry $jar 'META-INF/neoforge.mods.toml'
            Confirm-Check ($metadata -match ('version\s*=\s*"' + [regex]::Escape($item.version) + '"')) "$base version"
            if ($item.mod -eq 'goshopping') {
                Confirm-Check ($metadata.Contains('[1.3.1,2.0.0)')) 'Fenestra dependency range'
                Confirm-Check (!($jar.Entries.FullName -match 'ClientCheck|CategoryCheck|ServerSmoke|^com/fenestra/|/shaders/')) 'No QA classes, embedded library or shader source in Go Shopping'
                $pom = [xml](Get-Content "$repo/$base.pom" -Raw)
                $dep = $pom.project.dependencies.dependency
                Confirm-Check ($dep.groupId -eq 'com.fenestra' -and $dep.artifactId -eq 'fenestraui-neoforge' -and $dep.version -eq '1.3.1') 'POM dependency'
                $module = Get-Content "$repo/$base.module" -Raw | ConvertFrom-Json
                foreach ($variant in 'apiElements','runtimeElements') {
                    $variantData = $module.variants | Where-Object name -eq $variant
                    Confirm-Check ($variantData.dependencies.version.requires -contains '1.3.1') "$variant Fenestra version"
                }
            }
        } finally { $jar.Dispose() }
    }
    $backup = '../Verification/07/pre-stage07-maven/1.0.0/goshopping-neoforge-1.0.0-sources.jar'
    $old = [IO.Compression.ZipFile]::OpenRead((Resolve-Path $backup))
    $new = [IO.Compression.ZipFile]::OpenRead((Resolve-Path 'build/libs/goshopping-neoforge-1.0.0-sources.jar'))
    try {
        Confirm-Check (!($new.Entries.FullName -match 'ClientCheck|CategoryCheck|ServerSmoke')) 'No QA sources in published sources'
        $api = @($old.Entries.FullName -match '^com/goshopping/api/.+\.java$')
        if (!$api.Count) { throw 'Missing baseline API' }
        foreach ($entry in $api) {
            Confirm-Check ((Read-Entry $old $entry) -ceq (Read-Entry $new $entry)) "Stage 06 API unchanged $entry"
        }
    } finally { $new.Dispose(); $old.Dispose() }
} finally { Pop-Location }
