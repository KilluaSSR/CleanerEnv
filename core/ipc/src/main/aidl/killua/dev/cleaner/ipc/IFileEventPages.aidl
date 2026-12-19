package killua.dev.cleaner.ipc;

import killua.dev.cleaner.ipc.FileEventParcel;

interface IFileEventPages {
    List<FileEventParcel> load(int offset, int limit);
}
