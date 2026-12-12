#!/usr/bin/env bash
#
# The canary's release brake.
#
# Contract: the extractor version pinned in gradle/libs.versions.toml is a claim
# about the whole product — "this is what we ship". The claim is only usable if a
# canary run went green against exactly that pin. This script enforces that, and
# nothing else:
#
#   * pin moved since the last release tag + canary green      -> pass, tell the
#                                                                 maintainer to ship
#   * pin moved since the last release tag + canary not green  -> fail, loudly
#   * pin unchanged                            + canary not green -> fail, loudly,
#                                                                 because every
#                                                                 installed copy is
#                                                                 affected
#   * the canary printed a different version than the catalog   -> fail: a second
#                                                                 copy of the
#                                                                 version string
#                                                                 exists somewhere
#
# Inputs (environment, all optional so the script can be run by hand):
#   PIN             extractor version from gradle/libs.versions.toml
#   VERSION_CODE    versionCode parsed from app/build.gradle.kts
#   BASELINE_TAG    most recent release tag reachable from HEAD (empty if none)
#   BASELINE_PIN    newpipeExtractor value inside that tag
#   BASELINE_CODE   versionCode inside that tag
#   CANARY_OUTCOME  GitHub Actions outcome of the canary step
#   CANARY_LOG      file to read the canary's printed version from (default: canary.log)
#
# Deliberately dependency-free: no network, no jq, no API token. A gate that can
# fail because of a rate limit is worse than no gate.
set -uo pipefail

PIN="${PIN:-}"
VERSION_CODE="${VERSION_CODE:-unknown}"
BASELINE_TAG="${BASELINE_TAG:-}"
BASELINE_PIN="${BASELINE_PIN:-}"
BASELINE_CODE="${BASELINE_CODE:-unknown}"
CANARY_OUTCOME="${CANARY_OUTCOME:-}"
LOG="${CANARY_LOG:-canary.log}"

RUNBOOK="docs/release-runbook.md"

say() { printf '%s\n' "$*"; }

# Writes to the Actions job summary when running in CI, and to stdout anywhere.
summary() {
    say "$*"
    if [ -n "${GITHUB_STEP_SUMMARY:-}" ]; then
        printf '%s\n' "$*" >> "$GITHUB_STEP_SUMMARY"
    fi
}

# fatal <annotation title> <headline> [body lines...]
fatal() {
    local title="$1" headline="$2"
    shift 2
    say ""
    say "########################################################################"
    say "#  CANARY GATE: STOP"
    say "#"
    say "#  $headline"
    say "#"
    for line in "$@"; do
        say "#  $line"
    done
    say "########################################################################"
    say ""
    summary "## Canary gate: STOP — $headline"
    summary ""
    for line in "$@"; do
        summary "$line"
    done
    # A one-line annotation, so the failure is readable in the run list without
    # opening the log.
    echo "::error title=${title}::${headline} See the job log for the exact next step."
    exit 1
}

say "canary gate: pin=${PIN:-<unset>} versionCode=${VERSION_CODE} baseline_tag=${BASELINE_TAG:-<none>} baseline_pin=${BASELINE_PIN:-<none>} baseline_code=${BASELINE_CODE} canary=${CANARY_OUTCOME:-<unset>}"

if [ -z "$PIN" ]; then
    fatal "Extractor pin unreadable" \
        "gradle/libs.versions.toml was parsed to nothing, so nothing can be checked." \
        "Open gradle/libs.versions.toml and restore the line: newpipeExtractor = \"vX.Y.Z\"" \
        "The catalog is the only place the extractor version may live (ADR-0002)."
fi

changed=false
if [ -n "$BASELINE_PIN" ] && [ "$PIN" != "$BASELINE_PIN" ]; then
    changed=true
fi

# ---------------------------------------------------------------------------
# 1. Does the version the canary actually ran match the version we claim?
#    The canary prints "extractor: org.schabi.newpipe <version>" from a resource
#    generated out of the catalog (canary/build.gradle.kts processResources). If
#    those two ever disagree, a second copy of the version string has appeared
#    and every claim in this workflow is about the wrong artifact.
# ---------------------------------------------------------------------------
if [ "$CANARY_OUTCOME" = "success" ] && [ -f "$LOG" ]; then
    ran="$(sed -n 's/^extractor: org\.schabi\.newpipe[[:space:]]\+\([^[:space:]]*\).*$/\1/p' "$LOG" | head -n 1)"
    if [ -n "$ran" ] && [ "$ran" != "$PIN" ]; then
        fatal "Extractor version mismatch" \
            "the canary ran with $ran but gradle/libs.versions.toml pins $PIN." \
            "Two different versions of the extractor are being built from one catalog." \
            "Fix the catalog (or canary/build.gradle.kts processResources) before shipping." \
            "Never make this check pass by editing the message."
    fi
    say "gate: canary ran with ${ran:-<unparsed>}, catalog pins $PIN -> consistent"
fi

# ---------------------------------------------------------------------------
# 2. Not green. Say which failure this is, because the two have different
#    owners and different user-visible consequences.
# ---------------------------------------------------------------------------
if [ "$CANARY_OUTCOME" != "success" ]; then
    case "$CANARY_OUTCOME" in
        "" | skipped)
            # An earlier step failed (checkout, JDK, the pin parser) and the canary
            # never started. Do not claim anything about extraction health here.
            fatal "Canary did not run" \
                "the canary step never executed (an earlier step failed), so today's pinned extractor is unproven." \
                "Fix whatever failed above this step first: the checkout, the JDK, or the catalog" \
                "parser. Then re-run this workflow (workflow_dispatch) before drawing any conclusion" \
                "about the extractor." \
                "If the failed step was the pin reader, gradle/libs.versions.toml lost its" \
                "newpipeExtractor line: the catalog is the only place that version may live (ADR-0002)."
            ;;
    esac

    if $changed; then
        fatal "Extractor pin changed without a green canary" \
            "the pin moved from ${BASELINE_PIN} (shipped in ${BASELINE_TAG:-no release}) to ${PIN}, and the canary is ${CANARY_OUTCOME:-did not run} against it." \
            "This is the exact situation that must never become a release: an unverified" \
            "extractor would break playback for every family at once." \
            "" \
            "Do this, in order:" \
            "  1. Reproduce locally: ./gradlew --no-daemon :canary:run  (same commit, same pin)." \
            "  2. Classify it: upstream extraction break, YouTube client change, or our environment." \
            "  3. If the upstream tag is broken, revert the pin or bump to a newer tag and re-run." \
            "  4. Do not tag, do not publish, do not edit the assertion to make it pass." \
            "Full procedure: ${RUNBOOK} section 3 (bump and ship) and section 4 (red canary)."
    else
        fatal "Canary red on the shipped extractor" \
            "the pinned extractor ($PIN) has not changed since ${BASELINE_TAG:-the last build}, so the failure is on the side users already have installed." \
            "Assume playback is broken for every current user until proven otherwise." \
            "" \
            "Do this, in order:" \
            "  1. Read this run's log (artifact canary-log-*, or the step output): is it ContentNotAvailable," \
            "     403, an empty stream list, or a pot= line?" \
            "  2. Open a dated issue with the symptom and link the upstream tracker." \
            "  3. Post the status paragraph to the README download section (${RUNBOOK} section 4 has the" \
            "     paste-ready Turkish and English text). Say plainly that no update exists yet." \
            "  4. Do not publish a release until this is green. Do not tell users to reinstall." \
            "Full procedure: ${RUNBOOK} section 4 (canary red for a week)."
    fi
fi

# ---------------------------------------------------------------------------
# 3. Green. Two things can still be wrong, and both are bookkeeping: Android
#    refuses an update whose versionCode did not increase, and F-Droid refuses a
#    recipe whose changelog file is missing. Only the first is cheap to check
#    here; the second is checked by the release runbook.
# ---------------------------------------------------------------------------
if $changed; then
    case "$VERSION_CODE$BASELINE_CODE" in
        *[!0-9]*)
            say "gate: WARNING could not compare versionCode (${BASELINE_CODE} -> ${VERSION_CODE}); check it by hand before tagging"
            ;;
        *)
            if [ "$VERSION_CODE" -le "$BASELINE_CODE" ]; then
                fatal "Extractor pin changed without a versionCode bump" \
                    "the pin moved from ${BASELINE_PIN} to ${PIN}, but versionCode did not increase (${BASELINE_CODE} -> ${VERSION_CODE})." \
                    "Android and F-Droid both refuse an in-place update with a versionCode that" \
                    "does not go up, so no user could ever receive this fix — the release would" \
                    "look shipped and reach nobody." \
                    "" \
                    "Bump versionCode and versionName in app/build.gradle.kts (as literals), add" \
                    "fastlane/metadata/android/{tr,en-US}/changelogs/<versionCode>.txt, and push." \
                    "Full procedure: ${RUNBOOK} section 3 (bump and ship)."
            fi
            say "gate: versionCode ${BASELINE_CODE} -> ${VERSION_CODE} (increases; an update can be delivered)"
            ;;
    esac

    summary "## Canary gate: PASS — unreleased extractor pin went green"
    summary ""
    summary "- pin: \`${BASELINE_PIN}\` (in \`${BASELINE_TAG:-no release}\`) -> \`${PIN}\`"
    summary "- versionCode: \`${BASELINE_CODE}\` -> \`${VERSION_CODE}\`"
    summary "- next: ship the patch release per ${RUNBOOK} section 3. The tag must carry the"
    summary "  fastlane changelog file for this versionCode, or F-Droid shows nothing in \"What's New\"."
    say ""
    say "gate: PASS — the new pin is verified and the version numbers move with it; release it."
    exit 0
fi

summary "## Canary gate: PASS"
summary ""
summary "- pin: \`${PIN}\` (unchanged since \`${BASELINE_TAG:-no release yet}\`)"
summary "- the canary is green against what users already run; no release is implied by this run."
say ""
say "gate: PASS — pin unchanged and verified; nothing to release."
exit 0
