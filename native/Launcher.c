#include <mach-o/dyld.h>
#include <libgen.h>
#include <stdlib.h>
#include <stdio.h>
#include <unistd.h>
#include <limits.h>
int main(int argc,char **argv){
    char path[PATH_MAX],real[PATH_MAX];uint32_t len=sizeof(path);
    if(_NSGetExecutablePath(path,&len)||!realpath(path,real)||chdir(dirname(real))||chdir("../Resources"))return 1;
    char **args=calloc((size_t)argc+7,sizeof(char*));
    if(!args)return 2;
    args[0]="../runtime/bin/java";args[1]="-Xdock:name=Subnote";args[2]="-Xdock:icon=Subnote.icns";
    args[3]="-Xmx512m";args[4]="-jar";args[5]="Subnote.jar";
    for(int i=1;i<argc;i++)args[5+i]=argv[i];
    execv(args[0],args);perror("Subnote");return 3;
}
