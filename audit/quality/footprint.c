#include <mach/mach.h>
#include <stdio.h>
#include <stdlib.h>
#include <unistd.h>
#include <pthread.h>
#include <time.h>
// Link into the test helper only. The JVM loads a separate copy.
static void *sample_footprint(void *unused) {
    const char *path=getenv("SUBNOTE_METRICS_FILE");
    if(!path)return NULL;
    FILE *f=fopen(path,"a");
    if(!f)return NULL;
    for(;;){
        task_vm_info_data_t vm={0};
        mach_msg_type_number_t n=TASK_VM_INFO_COUNT;
        if(task_info(mach_task_self(),TASK_VM_INFO,(task_info_t)&vm,&n)==KERN_SUCCESS){
            fprintf(f,"%ld\t%d\t%llu\t%llu\n",(long)time(NULL),getpid(),
                (unsigned long long)vm.phys_footprint,(unsigned long long)vm.resident_size);
            fflush(f);
        }
        sleep(10);
    }
}
__attribute__((constructor)) static void start_sampling(void){
    pthread_t t;
    if(!pthread_create(&t,NULL,sample_footprint,NULL))pthread_detach(t);
}
