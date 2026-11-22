Set-StrictMode -Version Latest

# Clone the compiled synthetic package, including its CAB and production upgrade sequence.
# Each run gets its own MSI product family, component registrations and filesystem roots.
function New-InstallerUpgradeFixture {
    param(
        [Parameter(Mandatory)][string]$InputMsi,
        [Parameter(Mandatory)][string]$OutputMsi,
        [Parameter(Mandatory)][guid]$TestId,
        [Parameter(Mandatory)][string]$CaseRoot,
        [Parameter(Mandatory)][ValidateSet('Old', 'Update', 'Failure')][string]$Role
    )
    $caseRoot = (Resolve-Path -LiteralPath $CaseRoot).Path
    $outputMsi = [IO.Path]::GetFullPath($OutputMsi)
    if (!$outputMsi.StartsWith($caseRoot + '\', [StringComparison]::OrdinalIgnoreCase)) {
        throw 'Fixture MSI must be created inside its own test directory.'
    }
    $family = $TestId.ToString('B').ToUpperInvariant()
    if ($TestId -eq [guid]::Empty -or $family -eq '{2D13D644-7FAE-4FC2-9E41-E608B981A3D9}') {
        throw 'Use a fresh synthetic upgrade code for each test run.'
    }
    $productCode = [guid]::NewGuid().ToString('B').ToUpperInvariant()
    $registryKey = 'Software\nngGramInstallerTest-' + $TestId.ToString('N')
    $programRoot = (Join-Path $caseRoot 'shell') + '\'
    $dataRoot = (Join-Path $caseRoot 'data') + '\'

    [IO.File]::Copy((Resolve-Path -LiteralPath $InputMsi).Path, $outputMsi, $false)
    $db = [Microsoft.Deployment.WindowsInstaller.Database]::new($outputMsi, [Microsoft.Deployment.WindowsInstaller.DatabaseOpenMode]::Transact)
    function Set-FixtureRow([string]$sql, [object[]]$values) {
        $parameters = [Microsoft.Deployment.WindowsInstaller.Record]::new($values)
        try { $db.Execute($sql, $parameters) } finally { $parameters.Dispose() }
    }
    try {
        $summary = $db.SummaryInfo
        $summary.RevisionNumber = [guid]::NewGuid().ToString('B').ToUpperInvariant()
        if ($Role -eq 'Old') {
            # Shipped packages used the limited-privileges summary flag.
            $summary.WordCount = $summary.WordCount -bor 8
            Set-FixtureRow 'DELETE FROM `LaunchCondition` WHERE `Condition` = ?' @('NOT ALLUSERS')
            Set-FixtureRow 'DELETE FROM `InstallExecuteSequence` WHERE `Action` = ?' @('RequireElevatedUpgrade')
            Set-FixtureRow 'DELETE FROM `CustomAction` WHERE `Action` = ?' @('RequireElevatedUpgrade')
        }
        Set-FixtureRow 'UPDATE `Property` SET `Value` = ? WHERE `Property` = ?' @($productCode, 'ProductCode')
        Set-FixtureRow 'UPDATE `Property` SET `Value` = ? WHERE `Property` = ?' @($family, 'UpgradeCode')
        Set-FixtureRow 'UPDATE `Property` SET `Value` = ? WHERE `Property` = ?' @("nngGram installer fixture $family", 'ProductName')
        # UpgradeCode is part of the Upgrade table's primary key. Reinsert the
        # records to keep the compiler's same-version and downgrade boundaries.
        $upgrades = $db.OpenView('SELECT * FROM `Upgrade`')
        try {
            $upgrades.Execute()
            $rows = [Collections.Generic.List[object]]::new()
            while ($row = $upgrades.Fetch()) { $rows.Add($row) }
            $db.Execute('DELETE FROM `Upgrade`')
            foreach ($row in $rows) {
                try {
                    $row.SetString(1, $family)
                    $upgrades.Insert($row)
                } finally { $row.Dispose() }
            }
        } finally { $upgrades.Dispose() }
        foreach ($component in $db.ExecuteStringQuery('SELECT `Component` FROM `Component`')) {
            $digest = [Security.Cryptography.SHA256]::HashData([Text.Encoding]::UTF8.GetBytes("$family/$component"))
            $componentCode = [guid]::new([byte[]]$digest[0..15]).ToString('B').ToUpperInvariant()
            Set-FixtureRow 'UPDATE `Component` SET `ComponentId` = ? WHERE `Component` = ?' @($componentCode, $component)
        }
        foreach ($table in @('Registry', 'RegLocator')) {
            Set-FixtureRow ('UPDATE `{0}` SET `Key` = ? WHERE `Key` = ?' -f $table) @($registryKey, 'Software\nngGram\Installer')
            Set-FixtureRow ('UPDATE `{0}` SET `Key` = ? WHERE `Key` = ?' -f $table) @("$registryKey\Files", 'Software\nngGram\Installer\Files')
            foreach ($key in $db.ExecuteStringQuery(('SELECT `Key` FROM `{0}`' -f $table))) {
                if ($key -notin @($registryKey, "$registryKey\Files")) { throw "Unisolated $table entry in fixture." }
            }
        }
        # Redirect the parent of the empty-folder cleanup, both shortcut targets,
        # the fallback installation path and the config/data lookups on maintenance.
        Set-FixtureRow 'INSERT INTO `Directory` (`Directory`, `Directory_Parent`, `DefaultDir`) VALUES (?, ?, ?)' @('FixtureRoot', 'TARGETDIR', '.')
        Set-FixtureRow 'INSERT INTO `Property` (`Property`, `Value`) VALUES (?, ?)' @('FixtureRoot', $programRoot)
        foreach ($folder in @('UserProgramsFolder', 'ApplicationProgramsFolder')) {
            Set-FixtureRow 'UPDATE `Directory` SET `Directory_Parent` = ? WHERE `Directory` = ?' @('FixtureRoot', $folder)
        }
        Set-FixtureRow 'INSERT INTO `Directory` (`Directory`, `Directory_Parent`, `DefaultDir`) VALUES (?, ?, ?)' @('FixtureDesktop', 'FixtureRoot', 'Desktop')
        Set-FixtureRow 'UPDATE `Component` SET `Directory_` = ? WHERE `Directory_` = ?' @('FixtureDesktop', 'DesktopFolder')
        Set-FixtureRow 'UPDATE `Shortcut` SET `Directory_` = ? WHERE `Directory_` = ?' @('FixtureDesktop', 'DesktopFolder')
        Set-FixtureRow 'DELETE FROM `DrLocator` WHERE `Signature_` = ?' @('ExistingConfigDirectory')
        Set-FixtureRow 'INSERT INTO `DrLocator` (`Signature_`, `Path`, `Depth`) VALUES (?, ?, ?)' @('ExistingConfigDirectory', (Join-Path $caseRoot 'config'), 0)
        Set-FixtureRow 'UPDATE `CustomAction` SET `Target` = ? WHERE `Action` = ?' @($dataRoot, 'SetDefaultDataFolder')
        if ($Role -eq 'Failure') {
            # Flush InstallFiles and component registration inside the transaction.
            # A subsequent type-19 error must roll them back before InstallFinalize.
            if ('InstallExecute' -notin $db.ExecuteStringQuery('SELECT `Action` FROM `InstallExecuteSequence`')) {
                Set-FixtureRow 'INSERT INTO `InstallExecuteSequence` (`Action`, `Sequence`) VALUES (?, ?)' @('InstallExecute', 6500)
            }
            Set-FixtureRow 'INSERT INTO `CustomAction` (`Action`, `Type`, `Target`) VALUES (?, ?, ?)' @('NngGramFixtureFail', 19, 'Intentional synthetic upgrade failure')
            Set-FixtureRow 'INSERT INTO `InstallExecuteSequence` (`Action`, `Sequence`) VALUES (?, ?)' @('NngGramFixtureFail', 6599)
        }
        $db.Commit()
    } finally { $db.Dispose() }
    [pscustomobject]@{ Msi = $outputMsi; ProductCode = $productCode }
}

Export-ModuleMember -Function New-InstallerUpgradeFixture
