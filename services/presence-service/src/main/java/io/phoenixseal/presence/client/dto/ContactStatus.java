package io.phoenixseal.presence.client.dto;

/** Contact relationship status between two users. Used for presence visibility checks. */
public enum ContactStatus {
  /** Contact request is pending acceptance. */
  PENDING,
  /** Contact request has been accepted. */
  ACCEPTED,
  /** Contact has been blocked. */
  BLOCKED,
  /** No contact relationship exists. */
  NOT_FOUND
}
