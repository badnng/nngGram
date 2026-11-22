param([switch]$CompileSyntheticMsi, [switch]$TestSyntheticUpgrade, [switch]$ExpectUnelevatedRefusal, [switch]$SkipMsiValidation, [switch]$TestReparsePoint, [string]$WixDirectory)
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
if ($ExpectUnelevatedRefusal -and !$TestSyntheticUpgrade) { throw '-ExpectUnelevatedRefusal requires -TestSyntheticUpgrade.' }
Import-Module (Join-Path $PSScriptRoot 'InstallerPayload.psm1') -Force
$workspace = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
$caseName = 'installer-contracts-' + [Guid]::NewGuid().ToString('N')
$caseRoot = Join-Path $workspace ('build/' + $caseName)
New-Item -ItemType Directory -Path $caseRoot | Out-Null
$passed = [Collections.Generic.List[string]]::new()

function Assert-True([bool]$value, [string]$message) { if (!$value) { throw $message } }
function Assert-Rejected([scriptblock]$action, [string]$message) {
    $rejected = $false
    try { & $action | Out-Null } catch { $rejected = $true }
    Assert-True $rejected $message
}
function New-SyntheticPayload([string]$name) {
    $root = Join-Path $caseRoot $name
    New-Item -ItemType Directory -Path $root | Out-Null
    $nativeLibraries = @('libwinpthread-1.dll', 'libgcc_s_seh-1.dll', 'libstdc++-6.dll',
        'libcrypto-3-x64.dll', 'libssl-3-x64.dll', 'zlib1.dll', 'tdjni.dll')
    $files = @('nngGram.exe') + $nativeLibraries + @('bin/skiko-windows-x64.dll', 'bin/skiko-skottie-windows-x64.dll', 'bin/nucleus_tao.dll',
        'bin/libEGL.dll', 'bin/libGLESv2.dll', 'bin/jnidispatch.dll', 'media/ffmpeg.exe', 'media/ffprobe.exe',
        'tdlib.jar', 'TDLib-LICENSE.txt', 'media/FFmpeg-LICENSE.txt', 'licenses/synthetic/NOTICE.txt', 'extra/a & b.txt')
    foreach ($relative in $files) {
        $path = Join-Path $root $relative
        [void][IO.Directory]::CreateDirectory([IO.Path]::GetDirectoryName($path))
        if ($relative -match '\.(dll|exe)$') {
            # A non-executable synthetic header. The isolated upgrade test never launches it.
            $bytes = [byte[]]::new(128)
            $bytes[0] = 0x4d; $bytes[1] = 0x5a; $bytes[0x3c] = 64
            $bytes[64] = 0x50; $bytes[65] = 0x45; $bytes[68] = 0x64; $bytes[69] = 0x86
            $bytes[88] = 0x0b; $bytes[89] = 0x02
            [IO.File]::WriteAllBytes($path, $bytes)
        } else { [IO.File]::WriteAllText($path, 'Synthetic installer contract; contains no application or account data.') }
    }
    $manifest = @('format=1',
        'source.commit=9d92b49bc5d0d2e29fe518239af647a88f8680e6', 'architecture=x64', 'binding=official-java-jni',
        "load.order=$($nativeLibraries -join ',')")
    foreach ($relative in @('tdlib.jar') + $nativeLibraries) {
        $hash = (Get-FileHash -LiteralPath (Join-Path $root $relative) -Algorithm SHA256).Hash.ToLowerInvariant()
        $manifest += "sha256.$relative=$hash"
    }
    [IO.File]::WriteAllLines((Join-Path $root 'manifest.properties'), $manifest)
    return $root
}

$validRoot = New-SyntheticPayload 'valid'
$payload = Get-NngGramPayload $validRoot
Assert-True ($payload.Files.Count -eq 22) 'The full Native Image tree, including Skottie, all seven TDLib DLLs and nested assets, must be retained.'
$sourceOne = Join-Path $caseRoot 'first.wxs'
$sourceTwo = Join-Path $caseRoot 'second.wxs'
New-NngGramPayloadSource $payload $sourceOne
New-NngGramPayloadSource $payload $sourceTwo
Assert-True ((Get-FileHash $sourceOne).Hash -eq (Get-FileHash $sourceTwo).Hash) 'Payload component identities and XML must be deterministic.'
[xml]$xml = Get-Content -LiteralPath $sourceOne -Raw
$namespace = [Xml.XmlNamespaceManager]::new($xml.NameTable)
$namespace.AddNamespace('w', 'http://schemas.microsoft.com/wix/2006/wi')
Assert-True ($xml.SelectNodes('//w:File', $namespace).Count -eq $payload.Files.Count) 'Every actual payload file must be represented exactly once.'
Assert-True ($xml.SelectNodes('//w:File[@Id="MainExecutable"]', $namespace).Count -eq 1) 'The explicit launch action must bind the real root main executable.'
Assert-True ($xml.SelectNodes('//w:RemoveFile', $namespace).Count -eq 0) 'Generated uninstall actions must not use wildcard file deletion.'
$passed.Add('complete-and-deterministic-payload')

$ownedDirectories = @('INSTALLFOLDER') + @($xml.SelectNodes('//w:Directory', $namespace) | ForEach-Object { $_.Id })
$removals = @($xml.SelectNodes('//w:RemoveFolder', $namespace))
foreach ($directory in $ownedDirectories) {
    Assert-True (@($removals | Where-Object { $_.Directory -eq $directory -and $_.On -eq 'uninstall' }).Count -eq 1) 'Every program directory, including fileless ancestors, needs exactly one empty-folder cleanup row.'
}
Assert-True ($removals.Count -eq $ownedDirectories.Count) 'Generated cleanup must target only owned program directories.'
$passed.Add('all-program-ancestors-have-empty-only-cleanup')

$invalidRoot = New-SyntheticPayload 'missing-main'
Rename-Item -LiteralPath (Join-Path $invalidRoot 'nngGram.exe') -NewName 'renamed.exe'
Assert-Rejected { Get-NngGramPayload $invalidRoot } 'A folder without the actual main EXE must be rejected.'
$passed.Add('missing-executable-rejected')

$invalidRoot = New-SyntheticPayload 'missing-skottie'
Rename-Item -LiteralPath (Join-Path $invalidRoot 'bin/skiko-skottie-windows-x64.dll') -NewName 'renamed.dll'
Assert-Rejected { Get-NngGramPayload $invalidRoot } 'A folder without the Skottie runtime beside Skiko must be rejected.'
$passed.Add('missing-skottie-runtime-rejected')

$invalidRoot = New-SyntheticPayload 'mismatched-binding'
[IO.File]::AppendAllText((Join-Path $invalidRoot 'tdlib.jar'), 'changed')
Assert-Rejected { Get-NngGramPayload $invalidRoot } 'A mismatched pinned JNI binding must be rejected before any compiler runs.'
$passed.Add('binding-hash-mismatch-rejected')

$invalidRoot = New-SyntheticPayload 'mismatched-cpp-runtime'
[IO.File]::AppendAllText((Join-Path $invalidRoot 'libstdc++-6.dll'), 'changed')
Assert-Rejected { Get-NngGramPayload $invalidRoot } 'A native DLL with plus signs still requires its exact manifest SHA-256.'
$passed.Add('cpp-runtime-hash-mismatch-rejected')

$invalidRoot = New-SyntheticPayload 'manifest-parent-traversal'
$manifestPath = Join-Path $invalidRoot 'manifest.properties'
$manifestText = [IO.File]::ReadAllText($manifestPath).Replace('load.order=', 'load.order=../tdjni.dll,')
[IO.File]::WriteAllText($manifestPath, $manifestText)
Assert-Rejected { Get-NngGramPayload $invalidRoot } 'Manifest file names must never escape the root native directory.'
$passed.Add('manifest-parent-traversal-rejected')

$invalidRoot = New-SyntheticPayload 'x86-library'
$wrong = [IO.File]::ReadAllBytes((Join-Path $invalidRoot 'bin/libEGL.dll'))
$wrong[68] = 0x4c; $wrong[69] = 0x01
[IO.File]::WriteAllBytes((Join-Path $invalidRoot 'bin/libEGL.dll'), $wrong)
Assert-Rejected { Get-NngGramPayload $invalidRoot } 'A single foreign-architecture runtime library must be rejected.'
$passed.Add('mixed-architecture-rejected')

$invalidRoot = New-SyntheticPayload 'user-configuration'
[IO.File]::WriteAllText((Join-Path $invalidRoot 'tdlib.properties'), 'synthetic configuration must never ship')
Assert-Rejected { Get-NngGramPayload $invalidRoot } 'User configuration must not enter an installer payload.'
$passed.Add('user-configuration-rejected')

$invalidRoot = New-SyntheticPayload 'missing-license'
Rename-Item -LiteralPath (Join-Path $invalidRoot 'media/FFmpeg-LICENSE.txt') -NewName 'missing.txt'
Assert-Rejected { Get-NngGramPayload $invalidRoot } 'A runtime tool without its adjacent license must be rejected.'
$passed.Add('missing-runtime-license-rejected')

if ($TestReparsePoint) {
    $invalidRoot = New-SyntheticPayload 'reparse-child'
    New-Item -ItemType Junction -Path (Join-Path $invalidRoot 'linked-runtime') -Target $validRoot | Out-Null
    Assert-Rejected { Get-NngGramPayload $invalidRoot } 'A reparse child must be rejected before traversing its target.'
    $passed.Add('reparse-child-rejected-before-traversal')
}

[xml]$product = Get-Content -LiteralPath (Join-Path $workspace 'installer/windows/Product.wxs') -Raw
$productNamespace = [Xml.XmlNamespaceManager]::new($product.NameTable)
$productNamespace.AddNamespace('w', 'http://schemas.microsoft.com/wix/2006/wi')
$package = $product.Wix.Product.Package
Assert-True ($package.GetAttribute('InstallPrivileges') -eq 'elevated' -and !$package.HasAttribute('InstallScope') -and
    $null -eq $product.SelectSingleNode('//w:Property[@Id="ALLUSERS"]', $productNamespace) -and
    $null -ne $product.SelectSingleNode('/w:Wix/w:Product/w:Condition[normalize-space(.)="NOT ALLUSERS"]', $productNamespace)) 'MSI must allow elevation for rollback while requiring a per-user installation.'
$publishedUpgradeCode = '{2D13D644-7FAE-4FC2-9E41-E608B981A3D9}'
Assert-True ($product.Wix.Product.UpgradeCode -eq $publishedUpgradeCode -and $product.Wix.Product.Id -eq '*' -and
    $product.Wix.Product.MajorUpgrade.AllowSameVersionUpgrades -eq 'yes') 'Rebuilt and newer packages must replace the installed product in the published per-user upgrade family.'
$savedInstall = $product.SelectSingleNode('//w:Property[@Id="INSTALLFOLDER"]/w:RegistrySearch', $productNamespace)
$writtenInstall = $product.SelectSingleNode('//w:Component[@Id="InstallLocation"]/w:RegistryValue', $productNamespace)
Assert-True ($savedInstall.Root -eq 'HKCU' -and $savedInstall.Key -eq 'Software\nngGram\Installer' -and
    $savedInstall.Name -eq 'InstallFolder' -and $savedInstall.Win64 -eq 'yes' -and
    $writtenInstall.Root -eq $savedInstall.Root -and $writtenInstall.Key -eq $savedInstall.Key -and
    $writtenInstall.Name -eq $savedInstall.Name -and $writtenInstall.Value -eq '[INSTALLFOLDER]') 'Upgrade must recover the previous custom program directory from the same 64-bit per-user registry value.'
Assert-True ($product.SelectSingleNode('/w:Wix/w:Product/w:MajorUpgrade', $productNamespace).Schedule -eq 'afterInstallInitialize') 'Major upgrades must support rollback and remove old program files before installing new ones.'
Assert-True ($product.SelectNodes('//w:RemoveFile', $productNamespace).Count -eq 0) 'Product uninstall must never recursively delete account data.'
Assert-True ($product.SelectNodes('//w:CustomAction', $productNamespace).Count -eq 3) 'Only the elevation check, initial configuration helper and finished-page launch belong in this installer.'
Assert-True ($product.SelectSingleNode('//w:CustomAction[@Id="ConfigureInitialDataDirectory"]', $productNamespace).ExeCommand -eq '--configure-installation "[DATAFOLDER]." "[INSTALLFOLDER]."') 'The helper must receive exactly the selected unified data directory and install directory, with safe trailing-directory quoting.'
Assert-True ($product.SelectSingleNode('//w:CustomAction[@Id="ConfigureInitialDataDirectory"]', $productNamespace).Impersonate -eq 'yes') 'The helper must configure the installing user without elevation.'
Assert-True ($product.SelectSingleNode('//w:InstallExecuteSequence/w:Custom[@Action="ConfigureInitialDataDirectory"]', $productNamespace).InnerText.Contains('NOT NNGGRAM_EXISTING_CONFIG')) 'An upgrade must preserve existing local configuration.'
Assert-True ($product.SelectNodes('//w:Directory[@Id="DATAFOLDER"]//w:Component', $productNamespace).Count -eq 0) 'Data directory contents must never be owned by MSI uninstall.'
Assert-True ($null -ne $product.SelectSingleNode('//w:Directory[@Id="TARGETDIR"]/w:Directory[@Id="DATAFOLDER"]', $productNamespace)) 'The app-managed data path must stay outside MSI-managed user-profile directories.'
Assert-True ($product.SelectNodes('//w:Directory[@Id="NngGramConfigFolder"]', $productNamespace).Count -eq 0) 'The application configuration directory must not be authored as an MSI-owned folder.'
Assert-True ($product.SelectNodes('//w:RemoveFolder[@Directory="DATAFOLDER" or @Directory="NngGramConfigFolder"]', $productNamespace).Count -eq 0) 'Uninstall must not remove even an empty application data/configuration directory.'
$defaultData = $product.SelectSingleNode('//w:SetProperty[@Id="DATAFOLDER"]', $productNamespace)
Assert-True ($defaultData.Value -eq '[LocalAppDataFolder]nngGram\data\' -and $defaultData.Before -eq 'CostFinalize' -and
    $defaultData.Sequence -eq 'both' -and $defaultData.InnerText -eq 'NOT DATAFOLDER') 'The default path must resolve during both costing sequences and preserve an explicit user choice.'
Assert-True ($product.SelectSingleNode('//w:Property[@Id="MSIRESTARTMANAGERCONTROL"]', $productNamespace).Value -eq 'Disable') 'An installer must not force shutdown of an active TDLib client.'
Assert-True ($product.SelectSingleNode('//w:Property[@Id="REBOOT"]', $productNamespace).Value -eq 'ReallySuppress') 'An installer must not automatically reboot the user machine.'
$passed.Add('per-user-upgrade-family-and-previous-install-directory')
$passed.Add('owned-install-and-uninstall-boundaries')

$validationBuildName = $caseName + '-validate'
$validation = & (Join-Path $PSScriptRoot 'build-windows-installer.ps1') -AppDirectory $validRoot -BuildName $validationBuildName -ValidateOnly
Assert-True ($validation.Status -eq 'PAYLOAD_VALIDATED') 'Validation-only must finish without invoking an installer or compiler.'
Assert-True (!(Get-ChildItem -LiteralPath (Join-Path $workspace ('build/' + $validationBuildName)) -Filter '*.msi')) 'Validation-only must not generate an MSI.'
$passed.Add('validation-only-has-no-installer-side-effect')

# Test actual ZIP contents and source immutability with a complete synthetic PE/TDLib tree.
$packageRoot = New-SyntheticPayload 'release-source'
Copy-Item -LiteralPath (Join-Path $packageRoot 'nngGram.exe') -Destination (Join-Path $packageRoot 'media/ffplay.exe')
[IO.File]::WriteAllText((Join-Path $packageRoot 'nngGram.pdb'), 'Synthetic external debugging symbols.')
[IO.File]::WriteAllText((Join-Path $packageRoot 'bin/decoder.debug'), 'Synthetic external debugging symbols.')
[IO.File]::WriteAllText((Join-Path $packageRoot 'extra/unknown.lib'), 'Unknown files are retained; no unsafe whitelist shrinking.')
[IO.File]::WriteAllText((Join-Path $packageRoot 'manifest-owned.debug'), 'An explicitly pinned file may never be omitted.')
$protectedHash = (Get-FileHash -LiteralPath (Join-Path $packageRoot 'manifest-owned.debug')).Hash.ToLowerInvariant()
[IO.File]::AppendAllText((Join-Path $packageRoot 'manifest.properties'), "`nsha256.manifest-owned.debug=$protectedHash`n")
$packageBefore = Get-NngGramPayload $packageRoot
$packageName = $caseName + '-package'
$packaged = & (Join-Path $PSScriptRoot 'package-desktop.ps1') -AppDirectory $packageRoot -BuildName $packageName -Version '0.0.1' -SkipInstaller
$packageAfter = Get-NngGramPayload $packageRoot
$beforeKeys = @($packageBefore.Files | ForEach-Object { $_.Relative + '|' + $_.Sha256 })
$afterKeys = @($packageAfter.Files | ForEach-Object { $_.Relative + '|' + $_.Sha256 })
Assert-True (!(Compare-Object $beforeKeys $afterKeys)) 'Packaging must not mutate original Native Image inputs.'
$info = Get-Content -LiteralPath $packaged.BuildInfo -Raw | ConvertFrom-Json
Assert-True ($info.removedFiles.Count -eq 3) 'Only ffplay and external debug symbols may be removed.'
Assert-True ($info.sizes.sourceBytes - $info.sizes.stagedBytes -eq $info.sizes.removedBytes) 'Size savings must be measured in bytes from actual files.'
Assert-True ($info.artifacts.zip.sha256 -eq (Get-FileHash -LiteralPath $packaged.Zip).Hash.ToLowerInvariant()) 'Build information must report the actual ZIP SHA-256.'
Assert-True ($info.artifacts.zip.bytes -eq (Get-Item -LiteralPath $packaged.Zip).Length) 'Build information must report the actual compressed ZIP length.'
$extractRoot = Join-Path $caseRoot 'extracted'
[IO.Compression.ZipFile]::ExtractToDirectory($packaged.Zip, $extractRoot)
$extracted = Get-NngGramPayload (Join-Path $extractRoot 'nngGram')
$staged = Get-NngGramPayload (Join-Path ([IO.Path]::GetDirectoryName($packaged.BuildInfo)) $info.stagedAppDirectory)
Assert-True ($info.artifacts.zip.file -eq [IO.Path]::GetFileName($packaged.Zip)) 'Published artifact identities must be portable basenames, never runner-local absolute paths.'
Assert-True ($extracted.Files.Count -eq $staged.Files.Count) 'The ZIP must retain every staged runtime asset.'
foreach ($file in $extracted.Files) {
    $expected = $staged.Files | Where-Object Relative -EQ $file.Relative
    Assert-True ($file.Sha256 -eq $expected.Sha256) 'Every archived file must match the staged SHA-256.'
}
Assert-True (Test-Path -LiteralPath (Join-Path $extracted.Root 'extra/unknown.lib')) 'Unknown build-like extensions must be retained unless proven unnecessary.'
Assert-True (Test-Path -LiteralPath (Join-Path $extracted.Root 'manifest-owned.debug')) 'Every TDLib manifest-owned file must survive even if its extension matches debug symbols.'
Assert-True (!(Test-Path -LiteralPath (Join-Path $extracted.Root 'media/ffplay.exe'))) 'Unused ffplay must not enter the release archive.'
Assert-Rejected { & (Join-Path $PSScriptRoot 'package-desktop.ps1') -AppDirectory $packageRoot -BuildName $packageName -SkipInstaller } 'A release output directory must never be overwritten.'
$passed.Add('staged-only-size-reduction-zip-hashes-and-source-immutability')

$invalidRoot = New-SyntheticPayload 'empty-executable'
[IO.File]::WriteAllBytes((Join-Path $invalidRoot 'nngGram.exe'), [byte[]]::new(0))
Assert-Rejected { Get-NngGramPayload $invalidRoot } 'An empty application must never become an installer or archive.'
$passed.Add('empty-executable-rejected')

if ($CompileSyntheticMsi -or $TestSyntheticUpgrade) {
    $buildName = $caseName + '-synthetic-msi'
    $syntheticWixDirectory = if ($WixDirectory) { (Resolve-Path -LiteralPath $WixDirectory).Path } else { Join-Path $workspace 'build/wix311' }
    $compiled = & (Join-Path $PSScriptRoot 'build-windows-installer.ps1') -AppDirectory $validRoot -BuildName $buildName -ProductVersion '0.0.1' -WixDirectory $syntheticWixDirectory -SkipMsiValidation:$SkipMsiValidation
    Assert-True ($compiled.Status -eq 'MSI_COMPILED_NOT_INSTALLED') 'Synthetic package compilation must report its actual scope.'
    # Open only this synthetic MSI database read-only; never invoke an installation session.
    Add-Type -Path (Join-Path $syntheticWixDirectory 'Microsoft.Deployment.WindowsInstaller.dll')
    $summary = [Microsoft.Deployment.WindowsInstaller.SummaryInfo]::new($compiled.Msi, $false)
    try {
        Assert-True (($summary.WordCount -band 8) -eq 0) 'The compiled package must allow an elevated Windows Installer transaction to protect its rollback files.'
    } finally { $summary.Dispose() }
    $database = [Microsoft.Deployment.WindowsInstaller.Database]::new($compiled.Msi,
        [Microsoft.Deployment.WindowsInstaller.DatabaseOpenMode]::ReadOnly)
    try {
        Assert-True ($database.ExecuteStringQuery('SELECT `Value` FROM `Property` WHERE `Property`=''ALLUSERS''').Count -eq 0 -and
            'NOT ALLUSERS' -in $database.ExecuteStringQuery('SELECT `Condition` FROM `LaunchCondition`')) 'Compiled installs must default to per-user and reject machine scope.'
        $secureProperties = $database.ExecuteScalar('SELECT `Value` FROM `Property` WHERE `Property`=''SecureCustomProperties''').Split(';')
        foreach ($property in @('INSTALLFOLDER','DATAFOLDER','NNGGRAM_EXISTING_CONFIG','CREATE_START_MENU','CREATE_DESKTOP')) {
            Assert-True ($property -in $secureProperties) "The selected $property must reach the elevated installer service."
        }
        $view = $database.OpenView('SELECT `Dialog` FROM `Dialog`')
        $dialogs = @{}
        try {
            $view.Execute()
            while ($record = $view.Fetch()) { try { $dialogs[$record.GetString(1)] = $true } finally { $record.Dispose() } }
        } finally { $view.Dispose() }
        foreach ($dialog in @('WelcomeDlg', 'InstallDirDlg', 'DataDirectoryDlg', 'ShortcutOptionsDlg', 'VerifyReadyDlg', 'ExitDialog', 'MaintenanceTypeDlg')) {
            Assert-True ($dialogs.ContainsKey($dialog)) "The compiled database must contain its actual $dialog UI."
        }
        $view = $database.OpenView('SELECT `Dialog_`, `Control` FROM `Control`')
        $controls = @{}
        try {
            $view.Execute()
            while ($record = $view.Fetch()) {
                try { $controls[$record.GetString(1) + '/' + $record.GetString(2)] = $true } finally { $record.Dispose() }
            }
        } finally { $view.Dispose() }
        $view = $database.OpenView('SELECT `Dialog_`, `Control_` FROM `ControlEvent`')
        try {
            $view.Execute()
            while ($record = $view.Fetch()) {
                try { Assert-True ($controls.ContainsKey($record.GetString(1) + '/' + $record.GetString(2))) 'Every compiled navigation event must reference an actual control.' }
                finally { $record.Dispose() }
            }
        } finally { $view.Dispose() }
        $view = $database.OpenView('SELECT `Action`, `Sequence` FROM `InstallExecuteSequence`')
        $sequence = @{}
        try {
            $view.Execute()
            while ($record = $view.Fetch()) { try { $sequence[$record.GetString(1)] = $record.GetInteger(2) } finally { $record.Dispose() } }
        } finally { $view.Dispose() }
        Assert-True ($sequence['RemoveExistingProducts'] -gt $sequence['InstallInitialize'] -and
            $sequence['RemoveExistingProducts'] -lt $sequence['ProcessComponents']) 'The actual compiled upgrade removal must stay inside the rollback transaction before installing new components.'
        $elevationGate = 'RequireElevatedUpgrade'
        Assert-True ($database.ExecuteScalar('SELECT `Type` FROM `CustomAction` WHERE `Action`=''RequireElevatedUpgrade''') -eq 19 -and
            $sequence[$elevationGate] -gt $sequence['FindRelatedProducts'] -and $sequence[$elevationGate] -lt $sequence['InstallInitialize']) 'Unprivileged maintenance and upgrades must stop before entering the transaction.'
        Assert-True ($database.ExecuteScalar('SELECT `Condition` FROM `InstallExecuteSequence` WHERE `Action`=''RequireElevatedUpgrade''') -eq '(Installed OR WIX_UPGRADE_DETECTED) AND NOT MsiRunningElevated' -and
            $elevationGate -notin $database.ExecuteStringQuery('SELECT `Action` FROM `InstallUISequence`')) 'The elevation check must use server-side privilege state after related product discovery.'

        $view = $database.OpenView('SELECT `DirProperty`, `FileName`, `InstallMode` FROM `RemoveFile`')
        $removedDirectories = @{}
        try {
            $view.Execute()
            while ($record = $view.Fetch()) {
                try {
                    Assert-True ($record.GetString(1) -notin @('DATAFOLDER','NngGramConfigFolder')) 'Compiled uninstall must not target application data or configuration folders.'
                    if ($record.IsNull(2) -and $record.GetInteger(3) -eq 2) { $removedDirectories[$record.GetString(1)] = $true }
                } finally { $record.Dispose() }
            }
        } finally { $view.Dispose() }
        foreach ($directory in $ownedDirectories + @('UserProgramsFolder')) {
            Assert-True ($removedDirectories.ContainsKey($directory)) 'The compiled MSI must clean every empty program ancestor, including directories with only subdirectories.'
        }
    } finally { $database.Dispose() }
    # Costing and a directory selection only: never run INSTALL, AppSearch, the
    # configuration helper or any action which installs files/reads account config.
    $session = [Microsoft.Deployment.WindowsInstaller.Installer]::OpenPackage($compiled.Msi, $true)
    try {
        $session['INSTALLFOLDER'] = (Join-Path $caseRoot 'uncreated-program-target') + '\'
        foreach ($action in @('CostInitialize','SetDefaultDataFolder','FileCost','CostFinalize')) {
            $session.DoAction($action)
        }
        $actualData = $session.GetTargetPath('DATAFOLDER')
        $expectedData = Join-Path $session['LocalAppDataFolder'] 'nngGram/data'
        Assert-True ([IO.Path]::IsPathRooted($expectedData) -and $actualData.TrimEnd('\') -ieq $expectedData.TrimEnd('\')) 'Default data selection must resolve to the actual LocalAppData nngGram/data path.'
        $selectedData = (Join-Path $caseRoot 'uncreated-selected-data') + '\'
        $session.SetTargetPath('DATAFOLDER', $selectedData)
        Assert-True ($session.GetTargetPath('DATAFOLDER').TrimEnd('\') -ieq $selectedData.TrimEnd('\')) 'The real directory-selection API must retain an explicit user path.'
        Assert-True (!(Test-Path -LiteralPath $selectedData) -and !(Test-Path -LiteralPath (Join-Path $caseRoot 'uncreated-program-target'))) 'Costing must not create or install directories.'
    } finally { $session.Dispose() }
    $passed.Add('synthetic-costing-default-and-selected-data-directory')
    $passed.Add($(if ($SkipMsiValidation) { 'synthetic-wix-compilation-ice-skipped-not-installed' } else { 'synthetic-wix-compilation-ice-passed-not-installed' }))
}

if ($TestSyntheticUpgrade) {
    Import-Module (Join-Path $PSScriptRoot 'InstallerUpgradeFixture.psm1') -Force
    $transactionRoot = Join-Path $caseRoot 'upgrade'
    $fixtureId = [guid]::NewGuid()
    $program = Join-Path $transactionRoot 'program files'
    $config = Join-Path $transactionRoot 'config/tdlib.properties'
    $chatData = Join-Path $transactionRoot 'data/account-sentinel.bin'
    foreach ($path in @($config,$chatData)) {
        [void][IO.Directory]::CreateDirectory([IO.Path]::GetDirectoryName($path))
        [IO.File]::WriteAllText($path, [guid]::NewGuid().ToString())
    }
    $configHash = (Get-FileHash -LiteralPath $config).Hash
    $chatHash = (Get-FileHash -LiteralPath $chatData).Hash
    $marker = 'licenses/synthetic/NOTICE.txt'
    $obsolete = 'extra/a & b.txt'
    $newFile = 'extra/current-only.txt'
    $fixtures = @{}
    $roles = @('Old','Update')
    if (!$ExpectUnelevatedRefusal) { $roles += 'Failure' }
    foreach ($role in $roles) {
        $inputMsi = $compiled.Msi
        if ($role -ne 'Old') {
            $source = New-SyntheticPayload $role
            [IO.File]::WriteAllText((Join-Path $source $marker), $role)
            Rename-Item -LiteralPath (Join-Path $source $obsolete) -NewName 'current-only.txt'
            $built = & (Join-Path $PSScriptRoot 'build-windows-installer.ps1') -AppDirectory $source -BuildName "$caseName-$role" `
                -ProductVersion '0.0.1' -WixDirectory $syntheticWixDirectory -SkipMsiValidation:$SkipMsiValidation
            $inputMsi = $built.Msi
        }
        $fixtures[$role] = New-InstallerUpgradeFixture -InputMsi $inputMsi -OutputMsi (Join-Path $transactionRoot "$role.msi") `
            -TestId $fixtureId -CaseRoot $transactionRoot -Role $role
    }

    function Invoke-FixtureMsi([string]$stage, [string]$operation, [string]$package, [int]$expectedExit = 0, [string]$installFolder) {
        $log = Join-Path $transactionRoot "$stage.log"
        $start = [Diagnostics.ProcessStartInfo]::new((Join-Path ([Environment]::SystemDirectory) 'msiexec.exe'))
        $start.UseShellExecute = $false
        $start.CreateNoWindow = $true
        $start.Arguments = '{0} "{1}" /qn /norestart /L*V "{2}"' -f $operation, $package, $log
        if ($installFolder) {
            # msiexec parses PROPERTY="value with spaces", not a quoted whole assignment.
            $start.Arguments += ' INSTALLFOLDER="{0}"' -f $installFolder
        }
        $process = [Diagnostics.Process]::Start($start)
        try {
            $process.WaitForExit()
            Assert-True ($process.ExitCode -eq $expectedExit) "$stage returned $($process.ExitCode), expected $expectedExit. See $log"
        } finally { $process.Dispose() }
        $rollbackError = Select-String -LiteralPath $log -Quiet -Pattern '(?:\b1:\s*|Error\s+|错误\s*)1926\b'
        if ($rollbackError -and $stage.StartsWith('cleanup-')) {
            Write-Warning "Fixture cleanup also reported error 1926 in $log"
        } else {
            Assert-True (!$rollbackError) "Windows Installer reported error 1926 in $log"
        }
    }
    function Test-FixtureInstalled($fixture) {
        [Microsoft.Deployment.WindowsInstaller.ProductInstallation]::new($fixture.ProductCode).IsInstalled
    }
    function Assert-PreservedUserFiles {
        Assert-True ((Get-FileHash -LiteralPath $config).Hash -eq $configHash -and
            (Get-FileHash -LiteralPath $chatData).Hash -eq $chatHash) 'The upgrade must preserve the existing configuration and chat file byte for byte.'
    }
    try {
        Invoke-FixtureMsi 'install-old' '/i' $fixtures.Old.Msi -installFolder $program
        Assert-True ((Test-FixtureInstalled $fixtures.Old) -and (Test-Path -LiteralPath (Join-Path $program $obsolete)) -and
            (Get-FileHash -LiteralPath (Join-Path $program $marker)).Hash -eq (Get-FileHash -LiteralPath (Join-Path $validRoot $marker)).Hash) 'The old installation must contain the original payload in the selected program path.'
        if ($ExpectUnelevatedRefusal) {
            Invoke-FixtureMsi 'upgrade-refused' '/i' $fixtures.Update.Msi -expectedExit 1603
            $refusalLog = Join-Path $transactionRoot 'upgrade-refused.log'
            $gateMessage = $product.SelectSingleNode('//w:CustomAction[@Id="RequireElevatedUpgrade"]', $productNamespace).Error
            Assert-True (Select-String -LiteralPath $refusalLog -Quiet -SimpleMatch $gateMessage) 'The non-elevated upgrade must return the actionable elevation message.'
            Assert-True ((Test-FixtureInstalled $fixtures.Old) -and !(Test-FixtureInstalled $fixtures.Update) -and
                (Get-FileHash -LiteralPath (Join-Path $program $marker)).Hash -eq (Get-FileHash -LiteralPath (Join-Path $validRoot $marker)).Hash -and
                (Test-Path -LiteralPath (Join-Path $program $obsolete)) -and !(Test-Path -LiteralPath (Join-Path $program $newFile))) 'A refused upgrade must preserve the old registration and files.'
            $passed.Add('unelevated-upgrade-stops-with-original-program-and-data')
        } else {
            Invoke-FixtureMsi 'upgrade' '/i' $fixtures.Update.Msi
            Assert-True (!(Test-FixtureInstalled $fixtures.Old) -and (Test-FixtureInstalled $fixtures.Update) -and
                !(Test-Path -LiteralPath (Join-Path $program $obsolete)) -and (Test-Path -LiteralPath (Join-Path $program $newFile)) -and
                [IO.File]::ReadAllText((Join-Path $program $marker)) -ceq 'Update') 'A same-version replacement must update real bytes, remove obsolete files and reuse the saved program directory.'
            Assert-PreservedUserFiles
            Invoke-FixtureMsi 'failed-upgrade' '/i' $fixtures.Failure.Msi -expectedExit 1603
            Assert-True (Select-String -LiteralPath (Join-Path $transactionRoot 'failed-upgrade.log') -Quiet -SimpleMatch 'Intentional synthetic upgrade failure') 'The injected transaction failure must appear in the verbose log.'
            Assert-True ((Test-FixtureInstalled $fixtures.Update) -and !(Test-FixtureInstalled $fixtures.Failure) -and
                [IO.File]::ReadAllText((Join-Path $program $marker)) -ceq 'Update') 'A failed upgrade must restore the previous program bytes and its registration.'
            Assert-PreservedUserFiles
            Invoke-FixtureMsi 'uninstall' '/x' $fixtures.Update.ProductCode
            Assert-True (!(Test-FixtureInstalled $fixtures.Update) -and !(Test-Path -LiteralPath $program)) 'Uninstall must remove the updated program and registration.'
            $passed.Add('same-version-upgrade-rollback-and-uninstall-with-isolated-msi-identities')
        }
        Assert-PreservedUserFiles
    } finally {
        foreach ($fixture in $fixtures.Values) {
            if (Test-FixtureInstalled $fixture) {
                Invoke-FixtureMsi "cleanup-$($fixture.ProductCode)" '/x' $fixture.ProductCode
            }
        }
    }
}
$result = [pscustomobject]@{ Status = 'INSTALLER_CONTRACTS_PASSED'; Count = $passed.Count; Cases = @($passed);
    SyntheticOnly = $true; RealInstallerStarted = $false; SyntheticInstallerStarted = [bool]$TestSyntheticUpgrade; IceValidationSkipped = [bool]$SkipMsiValidation;
    ReparsePointFixtureRequested = [bool]$TestReparsePoint; Root = $caseRoot }
$result | ConvertTo-Json -Depth 3 | Set-Content -LiteralPath (Join-Path $caseRoot 'result.json') -Encoding utf8
$result
