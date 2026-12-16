/**
 * @author alex
 
Copyright 2009 Palm, Inc.  All rights reserved.

*/
// aliases
var logp = Mojo.Log.logProperties;
var info = Mojo.Log.info;
var warn = Mojo.Log.warn;
var error = Mojo.Log.error;
var log = info;
var curTicks = function() { return new Date().getTime() % 10000; };