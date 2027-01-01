/* SPDX-License-Identifier: AGPL-3.0-only
 * Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0
 *
 * The voice of the phone app: audio.cpp (Apache-2.0) as a small program that only the app can talk to, over the two
 * pipes it was started with. It opens no port and reads no other file than the voice.
 *
 *   taude-voice FAMILY MODEL THREADS
 *
 * For every line "voice TAB language TAB steps TAB text" it answers with "ok BYTES" and a WAV file of that size, or with
 * "no REASON". It ends when nobody is there to ask any more.
 */
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

#include "audiocpp.h"

#define LONGEST 65536

static FILE *answers;

static void no(const char *why) {
    char line[300];
    snprintf(line, sizeof line, "%s", why && *why ? why : "unknown error");
    for (char *c = line; *c; c++) if (*c == '\n' || *c == '\r') *c = ' ';
    fprintf(answers, "no %s\n", line);
    fflush(answers);
}

static void quiet(audiocpp_log_level level, const char *text, void *nobody) {
    (void)nobody;
    if (level == AUDIOCPP_LOG_LEVEL_ERROR) fputs(text, stderr);
}

static void put(uint8_t *to, uint32_t value, int bytes) {
    for (int i = 0; i < bytes; i++) to[i] = (uint8_t)(value >> (8 * i));
}

static void send_wav(const float *samples, size_t frames, int rate, int channels) {
    size_t count = frames * (size_t)channels;
    uint32_t size = (uint32_t)(count * 2);
    uint8_t *file = malloc(44 + (size_t)size);
    if (!file) { no("out of memory"); return; }
    memcpy(file, "RIFF....WAVEfmt ", 16);
    put(file + 4, 36 + size, 4);
    put(file + 16, 16, 4);
    put(file + 20, 1, 2);
    put(file + 22, (uint32_t)channels, 2);
    put(file + 24, (uint32_t)rate, 4);
    put(file + 28, (uint32_t)(rate * channels * 2), 4);
    put(file + 32, (uint32_t)(channels * 2), 2);
    put(file + 34, 16, 2);
    memcpy(file + 36, "data", 4);
    put(file + 40, size, 4);
    for (size_t i = 0; i < count; i++) {
        float value = samples[i] > 1.0f ? 1.0f : samples[i] < -1.0f ? -1.0f : samples[i];
        put(file + 44 + 2 * i, (uint32_t)(int32_t)(value * 32767.0f), 2);
    }
    fprintf(answers, "ok %zu\n", 44 + (size_t)size);
    fwrite(file, 1, 44 + (size_t)size, answers);
    fflush(answers);
    free(file);
}

static void say(audiocpp_session *session, const char *voice, const char *language, const char *steps, const char *text) {
    audiocpp_request *request = audiocpp_request_create();
    audiocpp_result *result = NULL;
    const float *samples = NULL;
    size_t frames = 0;
    int rate = 0, channels = 0;
    if (request && audiocpp_request_set_text(request, text, language) == AUDIOCPP_OK &&
        audiocpp_request_set_voice_id(request, voice) == AUDIOCPP_OK &&
        audiocpp_request_set_option(request, "num_inference_steps", steps) == AUDIOCPP_OK &&
        audiocpp_session_prepare(session, request) == AUDIOCPP_OK &&
        audiocpp_session_run(session, request, &result) == AUDIOCPP_OK &&
        audiocpp_result_audio(result, &samples, &frames, &rate, &channels) == AUDIOCPP_OK && frames > 0)
        send_wav(samples, frames, rate, channels);
    else
        no(audiocpp_last_error());
    audiocpp_result_free(result);
    audiocpp_request_free(request);
}

int main(int count, char **words) {
    if (count != 4) return 2;
    /* Whatever the libraries print must not get between the answers. */
    answers = fdopen(dup(STDOUT_FILENO), "wb");
    dup2(STDERR_FILENO, STDOUT_FILENO);
    if (!answers) return 2;
    audiocpp_log_set(quiet, NULL);

    audiocpp_registry *registry = NULL;
    audiocpp_model *model = NULL;
    audiocpp_session *session = NULL;
    audiocpp_model_config which = { .family_hint = words[1] };
    audiocpp_backend_config where = { .backend = "cpu", .threads = atoi(words[3]) };
    if (audiocpp_registry_create(NULL, &registry) != AUDIOCPP_OK ||
        audiocpp_model_load(registry, words[2], &which, NULL, &model) != AUDIOCPP_OK ||
        audiocpp_session_create(model, "tts", "offline", &where, NULL, &session) != AUDIOCPP_OK) {
        no(audiocpp_last_error());
        return 1;
    }
    static char line[LONGEST];
    while (fgets(line, sizeof line, stdin)) {
        line[strcspn(line, "\r\n")] = 0;
        char *language = strchr(line, '\t');
        char *steps = language ? strchr(language + 1, '\t') : NULL;
        char *text = steps ? strchr(steps + 1, '\t') : NULL;
        if (!text) { no("not a request"); continue; }
        *language++ = 0;
        *steps++ = 0;
        *text++ = 0;
        say(session, line, language, steps, text);
    }
    return 0;
}
