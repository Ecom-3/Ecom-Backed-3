package com.metaarch.orgaccess.identity;

public class StoreManagerAlreadyAssignedException extends RuntimeException {
  public StoreManagerAlreadyAssignedException() {
    super("This store already has an assigned store manager.");
  }
}
