# Sourced from the project root. Never publish a preview over a tested release.
case "$(printenv DSHREZ_THEME || true)" in
  stone)
    pkg="$PWD/build/carved-pkg"
    dist="$PWD/build/carved-dist"
    release=0.3.0-rc.4-z1.5.preview7
    debver=0.3.0~rc.4+z1.5~preview7
    ;;
  ''|upstream)
    pkg="$PWD/build/pkg"
    dist="$PWD/dist"
    release=0.3.0-rc.4-z1.5.base7
    debver=0.3.0~rc.4+z1.5~base7
    ;;
  *) echo 'Unknown DSHREZ_THEME' >&2;exit 1;;
esac
stage="$pkg/opt/dshrezver2004"
