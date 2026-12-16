/* Copyright 2009 Palm, Inc.  All rights reserved. */

SysPrefService = Foundations.Class.create({
    initialize: function(){
    },
});
	
SysPrefService.getDefaultRingtone = function(sceneController, parameters, callback) {
        return sceneController.serviceRequest(SysPrefServiceUrl, {
            method: 'getPreferences',
            onSuccess: callback,
            parameters: parameters
        });
}
	
SysPrefService.setDefaultRingtone = function(sceneController, parameters, callback) { 
        return sceneController.serviceRequest(SysPrefServiceUrl, {
            method: 'setPreferences',
            onSuccess: callback,
            parameters: parameters
        });
}

SysPrefService.addRingtone = function(sceneController, filePath, callback, errCallback) {
        return sceneController.serviceRequest(SysPrefServiceRingtoneUrl, {
            method: 'addRingtone',
            onSuccess: callback,
			onFailure: errCallback,
            parameters: {"filePath": filePath}
        });
}
	
SysPrefService.deleteRingtone = function(sceneController, filePath, callback){
		
        return sceneController.serviceRequest(SysPrefServiceRingtoneUrl, {
            method: 'deleteRingtone',
            onSuccess: callback,
			onFailure: callback,
            parameters: {"filePath": filePath}
        });
    },

SysPrefServiceUrl = 'palm://com.palm.systemservice/';
SysPrefServiceRingtoneUrl = 'palm://com.palm.systemservice/ringtone';