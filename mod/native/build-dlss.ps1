# SPDX-License-Identifier: MIT
# Builds AtlasShader's DLSS bridge on Windows (no NVIDIA SDK).
# usage: powershell -ExecutionPolicy Bypass -File build-dlss.ps1 <minecraft game dir>
# Needs the Visual Studio Build Tools with "Desktop development with C++" and the Vulkan headers: set VULKAN_SDK, or
# VULKAN_HEADERS to an include directory.
param([Parameter(Mandatory = $true)][string]$GameDir)
$ErrorActionPreference = 'Stop'
$inc = if ($env:VULKAN_HEADERS) { $env:VULKAN_HEADERS } elseif ($env:VULKAN_SDK) { "$env:VULKAN_SDK\Include" } else { throw 'set VULKAN_SDK or VULKAN_HEADERS' }
$vswhere = "${env:ProgramFiles(x86)}\Microsoft Visual Studio\Installer\vswhere.exe"
if (!(Test-Path $vswhere)) { throw 'Visual Studio Build Tools not found (install "Desktop development with C++")' }
$vs = & $vswhere -latest -products * -requires Microsoft.VisualStudio.Component.VC.Tools.x86.x64 -property installationPath
if (!$vs) { throw 'no Visual Studio with the C++ x64 tools found' }
$out = Join-Path $GameDir 'atlasshader\dlss'
New-Item -ItemType Directory -Force $out | Out-Null
$work = Join-Path ([IO.Path]::GetTempPath()) ("atlas-dlss-" + [guid]::NewGuid())
New-Item -ItemType Directory $work | Out-Null
try {
	$cmd = "call `"$vs\VC\Auxiliary\Build\vcvars64.bat`" >nul && cd /d `"$work`" && cl /nologo /O2 /MT /LD /std:c++17 /I`"$inc`" `"$PSScriptRoot\atlasshader_ngx.cpp`" advapi32.lib /Fe:`"$out\atlasshader_ngx.dll`""
	cmd /c $cmd
	if ($LASTEXITCODE) { throw 'building the bridge failed' }
	Write-Host "Built $out\atlasshader_ngx.dll"
} finally {
	Remove-Item -Recurse -Force $work -ErrorAction SilentlyContinue
}
