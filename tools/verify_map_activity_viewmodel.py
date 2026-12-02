#!/usr/bin/env python3
"""Static contract for MapActivity configuration-change state retention."""
from pathlib import Path
import re
import sys

ROOT = Path(__file__).resolve().parents[1]
JAVA = ROOT / "app/src/main/java/com/example/gpstest/MapActivity.java"
BUDGET_JAVA = ROOT / "app/src/main/java/com/example/gpstest/MapTraceRenderBudget.java"
source = JAVA.read_text(encoding="utf-8")
budget_source = BUDGET_JAVA.read_text(encoding="utf-8")
PASS = 0
FAIL = 0


def ok(condition: bool, message: str) -> None:
    global PASS, FAIL
    if condition:
        PASS += 1
        print(f"OK — {message}")
    else:
        FAIL += 1
        print(f"ERREUR — {message}")


def strip_comments(text: str) -> str:
    """Remove Java comments while preserving quoted strings and line layout."""
    out = []
    i = 0
    state = "code"
    while i < len(text):
        ch = text[i]
        nxt = text[i + 1] if i + 1 < len(text) else ""
        if state == "code":
            if ch == '"':
                out.append(ch); state = "string"; i += 1; continue
            if ch == "'":
                out.append(ch); state = "char"; i += 1; continue
            if ch == "/" and nxt == "/":
                out.extend("  "); state = "line_comment"; i += 2; continue
            if ch == "/" and nxt == "*":
                out.extend("  "); state = "block_comment"; i += 2; continue
            out.append(ch); i += 1; continue
        if state == "string" or state == "char":
            out.append(ch)
            if ch == "\\" and i + 1 < len(text):
                out.append(text[i + 1]); i += 2; continue
            if (state == "string" and ch == '"') or (state == "char" and ch == "'"):
                state = "code"
            i += 1; continue
        if state == "line_comment":
            if ch == "\n":
                out.append("\n"); state = "code"
            else:
                out.append(" ")
            i += 1; continue
        if state == "block_comment":
            if ch == "*" and nxt == "/":
                out.extend("  "); state = "code"; i += 2
            else:
                out.append("\n" if ch == "\n" else " "); i += 1
    return "".join(out)


def extract_block(text: str, opening_brace: int) -> str | None:
    depth = 0
    state = "code"
    i = opening_brace
    while i < len(text):
        ch = text[i]
        nxt = text[i + 1] if i + 1 < len(text) else ""
        if state == "code":
            if ch == '"': state = "string"
            elif ch == "'": state = "char"
            elif ch == "{": depth += 1
            elif ch == "}":
                depth -= 1
                if depth == 0: return text[opening_brace + 1:i]
        elif state in ("string", "char"):
            if ch == "\\": i += 1
            elif (state == "string" and ch == '"') or (state == "char" and ch == "'"):
                state = "code"
        i += 1
    return None


clean = strip_comments(source)
model_match = re.search(
    r"public\s+static\s+final\s+class\s+MapActivityViewModel\s+extends\s+ViewModel\s*\{",
    clean,
)
ok("import androidx.lifecycle.ViewModel;" in clean,
   "ViewModel AndroidX importé")
ok("import androidx.lifecycle.ViewModelProvider;" in clean,
   "ViewModelProvider AndroidX importé")
ok(model_match is not None,
   "MapActivityViewModel public, static, final et compatible avec la factory AndroidX")

model = ""
if model_match:
    opening = clean.find("{", model_match.start())
    extracted = extract_block(clean, opening)
    model = extracted or ""
    ok(extracted is not None, "corps du ViewModel correctement délimité")
else:
    ok(False, "corps du ViewModel correctement délimité")

ok(bool(re.search(r"public\s+MapActivityViewModel\s*\(\s*\)", model)),
   "constructeur public sans argument pour la factory ViewModel")
ok("private PreparedTrace preparedTrace;" in model and "private boolean followMe = true;" in model,
   "le ViewModel ne conserve que la trace préparée et le choix de suivi")
budget_clean = strip_comments(budget_source)
compaction_match = re.search(
    r"public\s+static\s+final\s+class\s+CompactionResult\s*\{",
    budget_clean,
)
compaction_model = ""
if compaction_match:
    compaction_opening = budget_clean.find("{", compaction_match.start())
    compaction_model = extract_block(budget_clean, compaction_opening) or ""
ok(bool(compaction_model)
   and "Collections.unmodifiableList(immutable)" in compaction_model
   and "Collections.unmodifiableList(new ArrayList<>(line))" in compaction_model,
   "CompactionResult publie une copie profonde immutable de chaque ligne et de l'enveloppe")
ok("PreparedTrace(MapTraceRenderBudget.CompactionResult compactedLines," in clean
   and "this.lines = compactedLines.lines;" in clean
   and "immutableLines(" not in clean,
   "PreparedTrace ne recopie pas les listes: il accepte uniquement le résultat immutable du budget")
ok("MapTraceRenderBudget.compactOverlayLines(" in clean,
   "les chemins vide et non vide construisent le contrat CompactionResult avant rétention")
for forbidden in ("Context", "Activity", "View", "MapRenderer", "ExecutorService", "Handler"):
    ok(re.search(r"\b" + forbidden + r"\b", model) is None,
       f"aucune référence {forbidden} retenue par le ViewModel")
ok("preparedTrace = null;" in model and "super.onCleared();" in model,
   "libération explicite de la trace lors de la destruction définitive du ViewModel")

ok("new ViewModelProvider(this).get(MapActivityViewModel.class)" in clean,
   "ViewModel obtenu depuis le ViewModelStore de MapActivity")
ok("currentPreparedTrace = mapActivityViewModel.preparedTrace;" in clean,
   "trace préparée restaurée lors de la recréation de l'Activity")
ok("followMe = mapActivityViewModel.followMe;" in clean,
   "préférence de suivi restaurée lors de la recréation de l'Activity")
ok("private void setFollowMe(boolean enabled)" in clean
   and "mapActivityViewModel.setFollowMe(enabled);" in clean,
   "modification du suivi synchronisée avec le ViewModel")
ok("setFollowMe(false);" in clean and "setFollowMe(!followMe);" in clean,
   "les interactions carte et bouton mettent à jour l'état conservé")
ok("mapActivityViewModel.setPreparedTrace(trace);" in clean,
   "nouvelle trace GPX publiée dans le ViewModel après application au renderer")
ok("drawPreparedTrace(currentPreparedTrace)" in clean,
   "trace restaurée réappliquée au nouveau renderer")

# ComponentActivity owns the final non-configuration callback. Any override or
# direct use of its legacy getter is a compile-time error or bypasses ViewModel.
ok(not re.search(r"\b(?:public|protected)\s+(?:final\s+)?Object\s+onRetainNonConfigurationInstance\s*\(", clean),
   "aucune surcharge interdite de onRetainNonConfigurationInstance")
ok("getLastNonConfigurationInstance(" not in clean and "RetainedMapState" not in clean,
   "ancien mécanisme de rétention manuelle entièrement retiré")
ok("onRetainCustomNonConfigurationInstance(" not in clean
   and "getLastCustomNonConfigurationInstance(" not in clean,
   "aucun hook personnalisé déprécié de rétention")

if FAIL:
    print(f"\nÉCHEC — {FAIL} contrôles, {PASS} réussis")
    sys.exit(1)
print(f"\nOK — {PASS} contrôles réussis, aucun échec")
