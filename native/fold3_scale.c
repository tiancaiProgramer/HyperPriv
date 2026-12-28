// Only for the babylon launcher build checked by FoldScale. No address, PID or
// scale can be supplied by the caller. Change only the two boxed grid limits.
#include <fcntl.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
#include <sys/system_properties.h>

#define COVER (198.0 / 254.0)
#define INNER 0.78
static int grid(const double *v) {
    // Dart boxed doubles: object header, value, repeated for each grid constant.
    const double *d = v + 1;
    if ((d[0] != .68 && d[0] != INNER) || (d[2] != .69 && d[2] != COVER)
            || d[4] != .52 || d[6] != .54 || d[8] != .72 || d[10] != 2.) return 0;
    for (int i=0; i<=10; i+=2) {
        uint32_t header;
        memcpy(&header, v+i, sizeof(header));
        if ((header >> 12) != 62) return 0;
    }
    return 1;
}

int main(int argc, char **argv) {
    char buf[512];
    if (argc != 2 || (strcmp(argv[1],"enable") && strcmp(argv[1],"disable"))) return 1;
    if (!__system_property_get("ro.product.device",buf) || strcmp(buf,"babylon")) return 2;
    int enable = !strcmp(argv[1],"enable");
    FILE *ps = popen("/system/bin/pidof com.miui.home","r");
    int pid=0, other;
    if (!ps || fscanf(ps,"%d%d",&pid,&other)!=1 || pid<=1 || pclose(ps)) return 3;
    snprintf(buf,sizeof(buf),"/proc/%d",pid);
    int dir=open(buf,O_RDONLY|O_DIRECTORY);
    if (dir<0) return 4;
    int cmd=openat(dir,"cmdline",O_RDONLY);
    if (cmd<0 || read(cmd,buf,sizeof(buf))<14 || memcmp(buf,"com.miui.home",14)) return 5;
    close(cmd);
    ssize_t n=readlinkat(dir,"exe",buf,sizeof(buf)-1);
    if (n<0) return 6;
    buf[n]=0;
    if (strcmp(buf,"/system_ext/bin/hyos_spawner")) return 7;
    int maps=openat(dir,"maps",O_RDONLY);
    if (maps<0) return 8;
    FILE *ranges=fdopen(maps,"r");
    int mem=openat(dir,"mem",O_RDWR);
    if (!ranges || mem<0) return 9;
    unsigned long found=0, start, end;
    int mapped=0;
    while (fgets(buf,sizeof(buf),ranges)) {
        if (strstr(buf," /product/priv-app/MiuiHome/MiuiHome.apk\n")) mapped=1;
        if (!strstr(buf,"[anon:dart-heap]") || !strstr(buf,"rw-p")
                || sscanf(buf,"%lx-%lx",&start,&end)!=2) continue;
        size_t size=end-start;
        if (!size || size>128*1024*1024) return 10;
        double *values=malloc(size);
        if (!values || pread(mem,values,size,start)!=(ssize_t)size) return 11;
        for (size_t i=0;i+12<=size/8;i++) {
            if (!grid(values+i)) continue;
            if (found) return 12;
            found=start+i*8;
        }
        free(values);
    }
    fclose(ranges);
    double before[12];
    if (!mapped || !found || pread(mem,before,sizeof(before),found)!=sizeof(before) || !grid(before)) return 13;
    double inner=enable?INNER:.68, cover=enable?COVER:.69;
    if (before[1]==inner && before[3]==cover) return 20; // already applied
    if (pwrite(mem,&inner,8,found+8)!=8) return 14;
    if (pwrite(mem,&cover,8,found+24)!=8) {
        if (pwrite(mem,before+1,8,found+8)!=8) return 16;
        return 15;
    }
    return 0;
}
