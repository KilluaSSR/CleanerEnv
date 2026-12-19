package killua.dev.cleaner.ipc;

import killua.dev.cleaner.ipc.WatchEventParcel;

interface IWatchEventPages {
    List<WatchEventParcel> load(int offset, int limit);
}
