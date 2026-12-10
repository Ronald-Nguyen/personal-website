# Demos built outside Docker

## XR-Meeting (`/demos/xr-meeting/`)

The Unity WebGL build is too large for Git and needs Unity 6000.6.5f1, so it is built by hand.

On the laptop that serves the site:

1. Once: in Unity Hub, sign in and install Unity **6000.6.5f1** with the module *Web Build Support*.
2. `powershell -ExecutionPolicy Bypass -File demos\build-xr-meeting.ps1 -Deploy`
   builds the player, copies it to `demos\xr-meeting\` and rebuilds the site.

The script passes `-webglRelease`. A checkout of xr-meeting whose `WebGLBuild.cs` does not
know that switch ignores it and produces a development build.

Visitors of `/demos/xr-meeting/` join the meeting `demo`; add `?session=Name` for another one.

Without a build, the placeholder page in `xr-meeting-placeholder/` is served instead.
The folder is ignored by Git, and the deploy only adds files, so the build survives deploys.
