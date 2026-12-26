#include <libavformat/avformat.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
static double t0;
static int next(AVFormatContext *f, int n, int stream, double *first, double *last, int *got) {
    AVPacket *p = av_packet_alloc(); int r = 0; *got = 0; *first = *last = -1;
    while (*got < n && (r = av_read_frame(f, p)) >= 0) {
        if (p->stream_index == stream && p->pts != AV_NOPTS_VALUE) {
            double t = p->pts * av_q2d(f->streams[stream]->time_base) - t0;
            if (*first < 0) *first = t; *last = t; (*got)++;
        }
        av_packet_unref(p);
    }
    av_packet_free(&p); return r;
}
int main(int c, char **v) {
    AVFormatContext *f = NULL; av_log_set_level(AV_LOG_ERROR);
    int r = avformat_open_input(&f, v[1], NULL, NULL);
    if (r < 0) { printf("OPEN FAILS %s\n", av_err2str(r)); return 1; }
    if ((r = avformat_find_stream_info(f, NULL)) < 0) { printf("INFO FAILS\n"); return 1; }
    int s = av_find_default_stream_index(f);
    t0 = f->start_time == AV_NOPTS_VALUE ? 0 : f->start_time / 1e6;
    printf("[%d streams %.1fs]", f->nb_streams, f->duration / 1e6);
    int bad = 0; double want = 0;
    for (int i = 2; i < c; i++) {
        double a, b; int got; int n = atoi(v[i] + 1);
        if (v[i][0] == 's') {
            want = n / 1000.0;
            r = av_seek_frame(f, -1, (int64_t)n * 1000 + (f->start_time == AV_NOPTS_VALUE ? 0 : f->start_time), AVSEEK_FLAG_BACKWARD);
            printf(" seek(%.3f)=%s", want, r < 0 ? av_err2str(r) : "ok"); if (r < 0) bad = 1;
        } else {
            r = next(f, n, s, &a, &b, &got);
            printf(" read %d: %.2f..%.2f%s", got, a, b, r < 0 ? " END" : "");
            if (got < n || (want >= 0 && (a > want + 0.6 || a < want - 5))) bad = 1;
            want = -1;
        }
    }
    printf(bad ? "  => BAD\n" : "  => good\n"); return bad;
}
