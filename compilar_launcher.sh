#!/usr/bin/env bash
set -uo pipefail

REPO="Jheriiko/termux-launcher"
REPO_DIR="$HOME/termux-launcher"
DEST="$HOME/storage/shared/Download"
FECHA="$(date +%Y%m%d_%H%M%S)"
LOG_FILE="$DEST/registro_compilacion_${FECHA}.txt"
LATEST_LOG="$DEST/registro_ultima_compilacion.txt"
TMP_DIR="$(mktemp -d "${TMPDIR:-/data/data/com.termux/files/usr/tmp}/build_XXXXXX")"
MSG="${1:-Actualización automática}"

cleanup() {
    rm -rf "$TMP_DIR"
}
trap cleanup EXIT

mkdir -p "$DEST"

ejecutar_flujo() {
    echo "=========================================="
    echo "REGISTRO DE COMPILACIÓN - $(date '+%Y-%m-%d %H:%M:%S')"
    echo "Repositorio: $REPO"
    echo "=========================================="

    cd "$REPO_DIR" || { echo "ERROR: No se encontró $REPO_DIR"; return 1; }

    PREV_RUN=$(gh run list --repo "$REPO" --branch main --limit 1 --json databaseId --jq '.[0].databaseId' 2>/dev/null || echo "")
    PUSHED=0

    if [ -n "$(git status --porcelain)" ]; then
        echo "[1/4] Subiendo cambios locales a GitHub..."
        git status -s
        git add -A
        git commit -m "$MSG"
        git push origin main || return 1
        PUSHED=1
    elif [ "$(git rev-list --count origin/main..HEAD 2>/dev/null || echo 0)" -gt 0 ]; then
        echo "[1/4] Subiendo commits pendientes a GitHub..."
        git push origin main || return 1
        PUSHED=1
    else
        echo "[1/4] Sin cambios locales pendientes; revisando última ejecución en main..."
    fi

    echo "Commit actual: $(git rev-parse --short HEAD) - $(git log -1 --pretty=%s)"

    if [ "$PUSHED" -eq 1 ]; then
        echo "[2/4] Esperando inicio del nuevo workflow en GitHub Actions..."
        for _ in $(seq 1 15); do
            sleep 2
            RUN_ID=$(gh run list --repo "$REPO" --branch main --limit 1 --json databaseId --jq '.[0].databaseId' 2>/dev/null || echo "")
            [ -n "$RUN_ID" ] && [ "$RUN_ID" != "$PREV_RUN" ] && break
        done
    else
        RUN_ID="$PREV_RUN"
    fi

    if [ -z "${RUN_ID:-}" ]; then
        echo "ERROR: No se encontró ninguna ejecución en la rama main."
        return 1
    fi

    echo "[3/4] Monitoreando compilación (Run ID: $RUN_ID)..."
    if gh run watch "$RUN_ID" --repo "$REPO" --exit-status; then
        STATUS=0
    else
        STATUS=1
    fi

    echo ""
    echo "=== RESUMEN DE PASOS EN GITHUB ACTIONS (Run $RUN_ID) ==="
    gh run view "$RUN_ID" --repo "$REPO" || true

    if [ "$STATUS" -eq 0 ]; then
        echo ""
        echo "[4/4] Compilación exitosa. Descargando APK en $DEST..."
        gh run download "$RUN_ID" --repo "$REPO" --dir "$TMP_DIR"
        find "$TMP_DIR" -type f -name "*.apk" -exec mv -f {} "$DEST/" \;
        echo "APKs disponibles en $DEST:"
        ls -lht "$DEST"/*.apk 2>/dev/null | head -n 5 || echo "No se encontraron archivos .apk en el artefacto."
    else
        echo ""
        echo "[4/4] La compilación falló. Extrayendo traza exacta del error..."
        gh run view "$RUN_ID" --repo "$REPO" --log-failed \
            | grep -E "error:|FAILURE:|Execution failed|What went wrong|Caused by:" -A 6 \
            | tail -n 120 || true
    fi

    echo ""
    echo "=========================================="
    echo "FIN DEL REGISTRO ($(date '+%Y-%m-%d %H:%M:%S')) - ESTADO: $([ "$STATUS" -eq 0 ] && echo 'ÉXITO' || echo 'FALLO')"
    echo "Archivo guardado en: $LOG_FILE"
    echo "=========================================="
    return "$STATUS"
}

ejecutar_flujo 2>&1 | tee "$LOG_FILE"
FINAL_CODE=${PIPESTATUS[0]}
cp -f "$LOG_FILE" "$LATEST_LOG"
exit "$FINAL_CODE"
