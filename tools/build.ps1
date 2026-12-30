# Build helper for the Lumen launcher in this environment.
#
# The JDK and Gradle distributions live outside the project (C:\Fable\.toolchain) so that
# nothing large ends up in the repository. JAVA_TOOL_OPTIONS works around a Windows
# AF_UNIX loopback limitation on this machine: Gradle's daemon needs -Djdk.net.unixdomain.tmpdir
# pointing at a writable directory, otherwise it fails with "Unable to establish loopback connection".
# The Gradle user home is remapped to an ASCII path: the test worker refuses to start when its
# classpath runs through a profile directory with non-ASCII characters in the name.
$ErrorActionPreference = 'Stop'

$env:JAVA_HOME = 'C:\Fable\.toolchain\jdk\jdk-21.0.13.1+2'
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
$env:JAVA_TOOL_OPTIONS = '-Djdk.net.unixdomain.tmpdir=C:\Fable\.toolchain\t'
New-Item -ItemType Directory -Force -Path 'C:\Fable\.toolchain\t' | Out-Null

$gradleHome = 'C:\Fable\.toolchain\gradle-home'
if (-not (Test-Path $gradleHome)) {
    New-Item -ItemType Junction -Path $gradleHome -Target "$env:USERPROFILE\.gradle" | Out-Null
}

$gradle = 'C:\Fable\.toolchain\gradle-dist\gradle-8.10.2\bin\gradle.bat'
& $gradle -p 'C:\Fable' -g $gradleHome @args --console=plain
exit $LASTEXITCODE