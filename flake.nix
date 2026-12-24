{
  description = "Grill Me: Android development environment";

  inputs = {
    nixpkgs.url = "github:NixOS/nixpkgs/nixos-unstable";
    android-nixpkgs = {
      url = "github:tadfisher/android-nixpkgs/stable";
      inputs.nixpkgs.follows = "nixpkgs";
    };
  };

  outputs =
    {
      self,
      nixpkgs,
      android-nixpkgs,
    }:
    let
      systems = [
        "x86_64-linux"
        "aarch64-darwin"
      ];
      forAllSystems = nixpkgs.lib.genAttrs systems;

      # Keep these versions in step with app/build.gradle.kts.
      androidSdkFor =
        system:
        android-nixpkgs.sdk.${system} (
          sdkPkgs: with sdkPkgs; [
            cmdline-tools-latest
            platform-tools
            platforms-android-37-0
            build-tools-37-0-0
            ndk-27-2-12479018
          ]
        );
    in
    {
      packages = forAllSystems (system: {
        android-sdk = androidSdkFor system;
        default = self.packages.${system}.android-sdk;
      });

      devShells = forAllSystems (
        system:
        let
          pkgs = nixpkgs.legacyPackages.${system};
          androidSdk = self.packages.${system}.android-sdk;
          sdkRoot = "${androidSdk}/share/android-sdk";
        in
        {
          default = pkgs.mkShell {
            packages = [
              pkgs.jdk21
              pkgs.gradle_9
              pkgs.python3
              pkgs.patch
              pkgs.cmake
              pkgs.ninja
              androidSdk
            ];

            JAVA_HOME = pkgs.jdk21.home;
            ANDROID_HOME = sdkRoot;
            ANDROID_SDK_ROOT = sdkRoot;
            # The aapt2 that Gradle downloads from Maven does not run on NixOS.
            GRADLE_OPTS = "-Dorg.gradle.project.android.aapt2FromMavenOverride=${sdkRoot}/build-tools/37.0.0/aapt2";

            shellHook = ''
              # The SDK's prebuilt CMake segfaults on NixOS, so point Gradle at the one from nixpkgs.
              if [ -f settings.gradle.kts ]; then
                printf 'cmake.dir=%s\n' "${pkgs.cmake}" > local.properties
              fi
              echo "Grill Me Android dev shell"
              echo "  Build:   ./gradlew assembleDebug"
              echo "  Install: adb install -r app/build/outputs/apk/debug/app-debug.apk"
            '';
          };
        }
      );
    };
}
