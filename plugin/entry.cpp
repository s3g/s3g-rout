#include <clap/clap.h>
bool CLAP_ABI routInit(const char *);
void CLAP_ABI routDeinit();
const void *CLAP_ABI routFactory(const char *);
extern "C" CLAP_EXPORT const clap_plugin_entry_t clap_entry = {
    CLAP_VERSION, routInit, routDeinit, routFactory};
