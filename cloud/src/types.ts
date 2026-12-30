export type UserRole = "user" | "helper" | "owner";
export type TicketStatus = "open" | "in_progress" | "closed";

export interface Env {
  DB: D1Database;
  AI_API_KEY?: string;
  AI_BASE_URL?: string;
  AI_MODEL?: string;
  OWNER_BOOTSTRAP_SECRET?: string;
  AI_DAILY_LIMIT?: string;
  AI_STAFF_DAILY_LIMIT?: string;
  CORS_ORIGIN?: string;
}

export interface UserRow {
  id: number;
  username_key: string;
  username: string;
  password_hash: string;
  password_salt: string;
  role: UserRole;
  created_at: number;
}

export interface PublicUser {
  id: number;
  username: string;
  role: UserRole;
  createdAt?: number;
}

export interface AuthSession {
  userId: number;
  username: string;
  role: UserRole;
  tokenHash: string;
  expiresAt: number;
  createdAt: number;
}

export interface TicketRow {
  id: number;
  user_id: number;
  subject: string;
  status: TicketStatus;
  assigned_helper_id: number | null;
  created_at: number;
  updated_at: number;
  closed_by: number | null;
  author_username?: string;
  assigned_helper_username?: string | null;
  message_count?: number;
}

export interface TicketMessageRow {
  id: number;
  ticket_id: number;
  sender_id: number;
  sender_role: UserRole;
  body: string;
  created_at: number;
  sender_username?: string;
}

export interface TicketAttachmentRow {
  id: number;
  ticket_id: number;
  filename: string;
  content_text: string;
  created_at: number;
}

export interface AnnouncementRow {
  id: string;
  title: string;
  body: string;
  cta_label: string | null;
  cta_url: string | null;
  is_active: number;
  created_by: string;
  created_at: string;
}

export interface SharedModpackRow {
  code: string;
  owner_id: number;
  title: string;
  mc_version: string;
  loader: string;
  manifest_json: string;
  downloads: number;
  created_at: number;
  version: number;
  updated_at: string | null;
  owner_username?: string;
}

export interface ShareModEntry {
  source: "modrinth" | "curseforge";
  projectId: string;
  versionId?: string;
  versionNumber?: string;
  name: string;
  fileName?: string;
}

export interface ShareManifest {
  formatVersion: 1;
  title: string;
  description?: string;
  mcVersion: string;
  loader: string;
  loaderVersion?: string;
  mods: ShareModEntry[];
}
