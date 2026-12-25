export type ProviderId = 'local' | 'sdcard' | 'usb' | 'telegram' | 'gdrive' | 'github' | 'webdav' | 'ftp';
export const LOCAL_PROVIDERS: readonly ProviderId[] = ['local', 'sdcard', 'usb'];

export interface FileEntry {
  provider: ProviderId;
  /** Path relatif terhadap root adapter, pemisah "/", tanpa "/" di depan. */
  path: string;
  size: number;
  modifiedAt: number;
  /** SHA-256 hex, HANYA jika provider benar-benar menyediakannya (mis. Drive sha256Checksum). */
  sha256?: string;
  /** ID asli di provider (file_id Drive, message id Telegram, dll). */
  remoteId?: string;
}

export interface ReadRange { start: number; end: number } // end eksklusif

/** Satu-satunya jembatan ke aplikasi. Implementasikan per provider; engine tidak menyentuh UI. */
export interface StorageAdapter {
  readonly provider: ProviderId;
  list(dir: string, signal?: AbortSignal): AsyncIterable<FileEntry>; // rekursif
  stat(path: string, signal?: AbortSignal): Promise<FileEntry | null>;
  openRead(path: string, range?: ReadRange, signal?: AbortSignal): AsyncIterable<Uint8Array>;
  /** Tidak boleh menimpa file yang sudah ada. Kembalikan entri hasil tulis (path bisa berbeda). */
  write(path: string, data: AsyncIterable<Uint8Array>, size: number, signal?: AbortSignal): Promise<FileEntry>;
  delete(path: string, signal?: AbortSignal): Promise<void>;
  /** Tidak boleh menimpa. */
  move(from: string, to: string, signal?: AbortSignal): Promise<void>;
}
export type AdapterMap = Partial<Record<ProviderId, StorageAdapter>>;

export type AutoSort = 'none' | 'type' | 'date' | 'type_date';

export interface FolderMappingRule {
  id: string;
  enabled: boolean;
  source: { provider: ProviderId; root: string };
  /** root = folder tujuan, atau "channelId/subfolder" untuk Telegram (ditangani adapter). */
  target: { provider: ProviderId; root: string };
  autoSort: AutoSort;
  /** Pola tambahan: nama segmen atau glob sederhana (* dan ?). */
  ignore: string[];
}

export type RestoreMode = 'restore_original' | 'preserve_in_new_folder' | 'flat';
export interface RestoreOptions {
  mode: RestoreMode;
  /** Wajib untuk preserve_in_new_folder dan flat. */
  destination?: { provider: ProviderId; root: string };
  conflict: 'skip' | 'rename';
}

/** Manifest backup: wajib disimpan aplikasi agar restore bisa mengembalikan lokasi asli. */
export interface BackupRecord {
  source: { provider: ProviderId; path: string };
  relativePath: string;
  target: { provider: ProviderId; path: string; remoteId?: string };
  size: number;
  sha256: string;
}

export type PlanAction = 'upload' | 'rename' | 'skip_identical' | 'skip_conflict';
export interface PlanItem {
  source: FileEntry;
  relativePath: string;
  target: { provider: ProviderId; path: string };
  action: PlanAction;
}

export interface DuplicateLocation { file: FileEntry; recommendation: 'keep' | 'delete'; reason: string }
export interface DuplicateGroup {
  key: string; // sha256:size
  sha256: string;
  size: number;
  locations: DuplicateLocation[];
  reclaimableBytes: number;
}

export type VerificationStatus = 'pending' | 'verified' | 'cloud_problem';
export type VerificationFailure =
  | 'LOCAL_MISSING' | 'CLOUD_MISSING' | 'ZERO_BYTE' | 'SIZE_MISMATCH'
  | 'HASH_MISMATCH' | 'BAD_HEADER' | 'SAME_LOCATION' | 'READ_ERROR';
export interface VerificationResult {
  local: FileEntry;
  cloud: { provider: ProviderId; path: string };
  status: VerificationStatus;
  /** true = dilarang dihapus otomatis. */
  locked: boolean;
  label: 'Aman Dihapus' | 'Cloud Bermasalah' | 'Menunggu Verifikasi';
  failure?: VerificationFailure;
  detail?: string;
  sha256?: string;
  checkedAt: number;
}

export interface LocationMismatch {
  local: FileEntry;
  remote: FileEntry;
  sha256: string;
  expectedRemotePath: string;
  actions: AlignAction[];
}
export interface AlignAction {
  type: 'move_remote' | 'move_local';
  provider: ProviderId;
  from: string;
  to: string;
  label: string;
}

export interface Failure { provider: ProviderId; path: string; error: string }
