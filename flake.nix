{
  description = "mc-shared-todo — Minecraft で一緒に遊ぶ人とやることリストを共有する Fabric mod";

  inputs = {
    nixpkgs.url = "github:NixOS/nixpkgs/nixos-unstable";
    flake-utils.url = "github:numtide/flake-utils";
  };

  outputs = { self, nixpkgs, flake-utils }:
    flake-utils.lib.eachDefaultSystem (system:
      let
        pkgs = import nixpkgs { inherit system; };
      in
      {
        devShells.default = pkgs.mkShell {
          packages = [ pkgs.zulu25 ];
          JAVA_HOME = pkgs.zulu25;
        };
      });
}
