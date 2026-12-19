package killua.dev.cleaner.ipc;

import killua.dev.cleaner.ipc.FileEntryParcel;

interface IMediaPages {
    List<FileEntryParcel> load(int offset, int limit);
}
