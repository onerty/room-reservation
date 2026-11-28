#!/usr/bin/env bash
# 로컬·검증·기준선 실행용 시험 RSA 키 쌍을 만듭니다(U3 cicd-pipeline 1절). 저장소에 두지 말고 build/ 아래에만 만드세요.
#   scripts/identity/dev-keys.sh <디렉터리> [kid]
# 만드는 파일: <디렉터리>/<kid>.private.pem(PKCS#8, 권한 600), <디렉터리>/public/<kid>.pem(SPKI)
# 이미 있으면 그대로 둡니다. 키 내용은 출력하지 않고, 앱에 넘길 변수 세 줄만 출력합니다.
set -euo pipefail

dir=${1:?Usage: dev-keys.sh <directory> [kid]}
kid=${2:-dev-1}
if [[ ! $kid =~ ^[A-Za-z0-9_.-]{1,64}$ ]]; then
  echo "kid must match ^[A-Za-z0-9_.-]{1,64}$" >&2
  exit 2
fi
command -v openssl >/dev/null || { echo "openssl is required" >&2; exit 2; }

private_key="$dir/$kid.private.pem"
public_dir="$dir/public"
public_key="$public_dir/$kid.pem"
mkdir -p "$public_dir"
if [[ ! -s $private_key || ! -s $public_key ]]; then
  umask 077
  openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out "$private_key" 2>/dev/null
  chmod 600 "$private_key"
  openssl pkey -in "$private_key" -pubout -out "$public_key" 2>/dev/null
fi

abs() { (cd "$(dirname "$1")" && printf '%s/%s\n' "$PWD" "$(basename "$1")"); }
echo "IDENTITY_JWT_PRIVATE_KEY_FILE=$(abs "$private_key")"
echo "IDENTITY_JWT_KID=$kid"
echo "IDENTITY_JWT_PUBLIC_KEYS_DIR=$(abs "$public_dir")"
