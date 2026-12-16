/*
 * All scenes will be added to this array
 
Copyright 2009 Palm, Inc.  All rights reserved.

*/
PickerAssistant = Foundations.Class.create({
    initialize: function(sceneParams){
        // TODO Mojo.assert(params.onSelect, 'Mojo.Picker.pickFiles parameter requires an onSelect method taking a file argument');
        log('PickerAssistant(%j)', sceneParams);
        this.sceneParams = sceneParams;
        this.params = sceneParams.params;
        
        // Common prefix for view name
        this.viewPrefix = '';
        
        // Common path for extractfs
        this.extractfsPrefix = "/var/luna/data/extractfs";
        
        // Needed service
        // Handle parameter { mock: true }
        if (this.params._mockData) {
            this.filesListService = new MockFilesListService(this.params._mockData);
        }

        // Handle the views argument
        this.initViews();
        
        // We need to know what is the current view
        // This object is created after the view is created!
        this.currentView = Mojo.FilePicker.findDefaultView(this.params);
        this.initialView = this.currentView;
	this.watchState();

		this.loadMediaLibraries();
	},

	watchState: function() {
		if (this.stateRequest) {
			this.stateRequest.cancel();
		}
		this.stateRequest = new Mojo.Service.Request(
		'palm://com.palm.filenotifyd',
		{
			method: 'state',
			onComplete: this.stateChange.bind(this),
			parameters: {subscribe: true, watch: true}
		}, { resubscribe: true });
	},

	stateChange: function(response)
	{
		if (!response || !response.returnValue)
		{
			Mojo.Log.info("Error, unexpected state response!");
			response.state = "error";
		}

		if (response.fired) {
			this.watchState();
		}

		if (this.state == response.state)
		{
			Mojo.Log.info("Indexer state same as last.");
			return;
		}
		Mojo.Log.info("Indexer state change:", response.state,
						"(", response.stateCode, ")");

		this.state = response.state;

		if (this.state != "idle")
		{
			this.addSpinnerUI();
		}
		else if (this.blockElement)
		{
			this.removeSpinnerUI();
			
			//If the top scene is Ringtone or Audio then we don't need to pop the scene. 
			if (this.currentView === 'ringtone' || this.currentView === 'audio') {
				return;
			}
			
			//If new picture taken, do not pop the scene. we are suppose to push ImageFull scene with the new image file.
			if(this.newImageCaptured)
				return;
				
			this.getStageController().popScenesTo(this.currentView);
			this.getStageController().swapScene({
				name: this.currentView,
				transition: Mojo.Transition.crossFade
			}, this.sceneParams);
		}
	},
    
	addSpinnerUI: function()
	{
		if (this.blockElement)
		{
			return;
		}
		var controller = this.currentSceneAssistant.controller;
		if (!controller)
		{
			Mojo.Log.error("Failed to find controller for scene!");
			return;
		}
		this.blockElement = controller.document.createElement("div");
		var spinnerElement = controller.document.createElement("div");

		this.blockElement.className = "palm-scrim";
		spinnerElement.setAttribute("x-mojo-element", "Spinner");
		spinnerElement.identify();

		this.blockElement.appendChild(spinnerElement);
		controller.document.getElementsByTagName("body")[0].appendChild(
							this.blockElement);
		controller.setupWidget(spinnerElement.id,
				{spinnerSize: 'large'}, {spinning: true});
		controller.instantiateChildWidgets(this.blockElement);
		spinnerElement.mojo.start();
	},

	removeSpinnerUI: function()
	{
		if (!this.blockElement)
		{
			return;
		}
		var controller = this.currentSceneAssistant.controller;
		if (!controller)
		{
			Mojo.Log.error("Failed to find controller for scene!");
			return;
		}

		this.blockElement.firstChild.mojo.stop();
		this.blockElement.removeChild(this.blockElement.firstChild);
		this.currentSceneAssistant.controller.document.getElementsByTagName("body")[0].removeChild(this.blockElement);
		delete this.blockElement;
	},

    setupMenu: function(scene){
        // Only display if there is more than one button!
        // log('setupMenu %s', this.cmdMenuModel.items[1].items.length);
        if (this.cmdMenuModel.items[1].items.length > 1) {
            this.cmdMenuModel.items.toggleCmd = this.currentView;
            scene.controller.setupWidget(Mojo.Menu.commandMenu, {menuClass: 'file-picker-command-menu'}, this.cmdMenuModel);
        }

	scene.controller.document.body.addClassName("file-picker");
    },
    
    // @private
    goToView: function(view){
        // is not initialized right away
        var stageController = this.getStageController();
        var currentView = this.currentView;
        
        if (currentView) {
            if (currentView == view) {
                return;
            }
            
            // pop current
            // need to pop back to the base scene!
            //log('Popping to %s', currentView);
            stageController.popScenesTo(currentView);
        }
        
        this.currentView = view;
        
        var scene = PickerAssistant.getScene(view);
        
        if (currentView) {
            //log('Swapping to: %s', scene);
            stageController.swapScene(
	    	{name: scene, transition: Mojo.Transition.crossFade},
		this.sceneParams);
        }
        else {
            //log('Pushing scene: %s', scene);
            stageController.pushScene(scene, this.sceneParams);
        }
    },
    
    initViews: function(){
        var menu = {};
        menu.image = {
            icon: 'fp-image',
            command: 'imagealbum',
            width: 80
        };
        menu.audio = {
            icon: 'fp-audio',
            command: 'audio',
            width: 80
        };
        menu.video = {
            icon: 'fp-video',
            command: 'videoalbum',
            width: 80            
        };
        menu.file = {
            icon: 'fp-other',
            command: 'files',
            width: 80            
        };
        menu.ringtone = {
            icon: 'fp-audio',
            command: 'ringtone',
            width: 80            
        };
        
        // Todo use icon instead!
        // however that does not work yet as the item looks not large enough
        // width = 64 is causing weird behavior too
        
        this.cmdMenuModel = {
            visible: true
        };
        this.cmdMenuModel.items = [];
        
        var group;
        
        // kind override kinds
        if (this.params.kind) {
            this.params.kinds = [this.params.kind];
        }
        
        if (this.params.kinds) {
            group = {
                items: []
            };
            for (var i = 0; i < this.params.kinds.length; i++) {
                kind = this.params.kinds[i];
                group.items.push(menu[kind]);
                if (this.params.defaultKind) {
                    if (kind == this.params.defaultKind) {
                        group.toggleCmd = menu[kind].command;
                    }
                }
            }
            
            if (!group.toggleCmd) {
                group.toggleCmd = menu[this.params.kinds[0]].command;
            }
            
        }
        else {
            group = {
                items: [menu.image, menu.video, menu.audio, menu.file]
            };
            
            group.toggleCmd = 'files';
            
            // Default set?
            if (this.params.defaultKind) {
                group.toggleCmd = menu[this.params.defaultKind].command;
            }
        }
        
        this.defaultView = group.toggleCmd;
        
        var dividerItem = {};
        this.cmdMenuModel.items[0] = dividerItem;
        this.cmdMenuModel.items[1] = group;
        this.cmdMenuModel.items[2] = dividerItem;
        
    },
    
    // Init the scene - to be called by all scene
    initView: function(scene){
        this.currentSceneAssistant = scene;
        //this.getStageController();
        scene.pickerAssistant = this;
    },
    
    /**
     * init a top view (i.e. imagealbum, list, audio, video but not their sub scene)
     * @param {Object} scene
     */
    initTopView: function(scene){
        this.initView(scene);
        scene.topView = true;
    },
    
    select: function(file){
        // is not initialized right away
        var stageController = this.getStageController();
        
        if ((!file) || (!file.fullPath)) {
            warn('unknown file full path');
        }
        
		if (this.stateRequest) {
			this.stateRequest.cancel();
			delete this.stateRequest;
		}
        
        // caller
        var caller;
        if (!this.params._noCrossApp) {
            caller = this.getCrossAppAssistant();
        }
        
	Mojo.Log.info("Selected:", Object.toJSON(file));
        // Handle _noExit (for test and the files app)
        if (!this.params._noExit) {
			// Need to pop all scenes
		Mojo.Log.info("Popping final scene");
			stageController.popScenesTo(this.currentView);
			stageController.popScene();
		}

	Mojo.Log.info("Calling select callback");
        
        // Select!
        if (this.params._hasSelectCallback) {
            if (this.params._noCrossApp) {
                if (!this.params.onSelect(file)) {
                    return;
                }
            }
            else {
                caller.sendCallback(undefined, {
                    select: file
                });
            }
        }
    },
	
	cancel: function(){
        // is not initialized right away
        var stageController = this.getStageController();
        
        // Handle _noExit (for test and the files app)
        if (this.params._noExit) {
            return;
        }
        
		if (this.stateRequest) {
			this.stateRequest.cancel();
			delete this.stateRequest;
		}

        // For cross app need to get caller information
        var caller;
        if (this.params._hasCancelCallback) {
            if (!this.params._noCrossApp) {
                caller = this.getCrossAppAssistant();
            }
        }
        
        // Need to pop all scenes
        stageController.popScenesTo(this.currentView);
        stageController.popScene();
        
        // Call the callback
        if (this.params._hasCancelCallback) {
            if (this.params._noCrossApp) {
                this.params.onCancel();
            }
            else {
                caller.sendCallback(undefined, {
                    cancel: true
                });
            }
        }
    },
	
	sendCommandToApp: function(cmdObj) {
		// For cross app need to get caller information
        var caller;
        if (!this.params._noCrossApp) {
           caller = this.getCrossAppAssistant();
        }
		
		if(caller && this.params._hasCommandCallback) {
			caller.sendCallback(undefined, {
                    command: cmdObj
                });
		} 
	},
    
    /**
     * Handle common commands
     *
     * @param {Object} event
     * @param {Object} scene, if the scene is a top scene, we do cancel!
     */
    handleCommonCommands: function(event, scene){
        // log('handleCommonCommands %s %s %s', event.type, scene, scene.topView);
        if (event.type == Mojo.Event.back) {
            // Is the scene a top view (we set this flag 'topView' in the picker assistant)
            if (scene && scene.topView) {
                // Workaround for the files app and test apps
                // We don't want to cancel
                // But want the screen to minimize...
                if (this.params._noExit) {
                    event.stopPropagation();
                    return true;
                }
                
                event.stop();
                this.cancel();
                return true;
            }
        }
        if (event.type == Mojo.Event.command) {
            // log(event.command);
            switch (event.command) {
                case 'imagealbum':
                case 'audio':
                case 'videoalbum':
                case 'files':
                case 'ringtone':
                    this.goToView(event.command);
                    event.stop();
                    return true;
				case Mojo.Menu.helpCmd:
					this.sendCommandToApp({type:Mojo.Event.command, command:Mojo.Menu.helpCmd});
					return true;
            }
        }
    },
	
	/**
	 * To Check the image was copied via media sync. 
	 * @param {Object} url
	 */
	isMediaSynced: function(url) {
		if (!url) {
			return false;
		}
		return ((url.startsWith("/") && url.indexOf(":")) >= 0);
	},
    
    /**
     * @private
     *
     * Get the action name (default is currently attach but should be open (or select)
     *
     * @param {Object} event
     * @param {Object} scene, if the scene is a top scene, we do cancel!
     */
    getActionName: function(){
        this.initAction();
        return this.actionName;
    },
    
    /**
     * @private
     *
     * Return an icon url
     *
     * @param {Object} event
     * @param {Object} scene, if the scene is a top scene, we do cancel!
     */
    getActionType: function(){
        this.initAction();
        return this.actionType;
    },
    
    /**
     * @private
     *
     * Init the action based on the actionType parameter
     *
     * @param {Object} event
     * @param {Object} scene, if the scene is a top scene, we do cancel!
     */
    initAction: function(){
        // Init the action only once
        if (!this.action) {
        
            // TODO For now the default is 'Attach', it should become 'open' soon
            var defaultActionType = 'open';
            
            var actions = {
                open: {
                    name: $L('Open photo')
                },
                attach: {
                    name: $L('Attach Photo')
                }
            };
            
            this.actionType = this.params.actionType || defaultActionType;
            this.action = actions[this.actionType];
            
            // action type not found, create one
            if (!this.action) {
                this.actionType = defaultActionType;
                this.action = actions[this.actionType];
            }
            
            this.actionName = this.params.actionName || this.action.name;
        }
        return this.action;
    },
	
	loadMediaLibraries: function() {
		this.videoLibrary = MojoLoader.require({
    		name: "metascene.videos",
   			version: "1.0"
		})["metascene.videos"];		
	},
	
	setNewImageCaptured: function(newImage) {
		this.newImageCaptured = newImage;
	},
});

/* 	 
 * @private
 * Get a scene description from a view to work in the framework
 */
PickerAssistant.getScene = function(view){
    return view;
    /*
     return {
     name: view,
     assistantConstructor: Scenes[view],
     sceneTemplate: homePath + 'app/views/' + view + '/' + view + '-scene'
     };
     */
};

/**
 * Get the stage controller. compute it with whatever information we have
 *
 */
PickerAssistant.prototype.getStageController = function(){
    // FIXME
    // we need to store callback information
    // log('stage controller %s', this.stageController);
    if (!this.stageController) {
        this.stageController = this.currentSceneAssistant.controller.stageController;
        // log('stage controller now %s', this.stageController);
    }
    return this.stageController;
};


/**
 * Get the cross app assistant. compute it with whatever information we have
 *
 * Getting it requires the stageController which is not an information we have right at the beginning
 */
PickerAssistant.prototype.getCrossAppAssistant = function(){
    // FIXME
    // log('crossAppAssistant %s', this.crossAppAssistant);
    if (!this.crossAppAssistant) {
        this.crossAppAssistant = this.getStageController().getScenes()[0].assistant;
        // log('crossAppAssistant now %s', this.crossAppAssistant);
    }
    return this.crossAppAssistant;
};

/**
 * Called by each top view assistant (audio/files/video/ringtones/imagealbum)
 *
 * The trick is that the first scene is pushed by the framework so the PickerAssistant
 * might not exist yet
 *
 * @param {Object} assistant
 * @param {Object} params
 */
PickerAssistant.initTopView = function(assistant, params){
    // log('PickerAssistant.initTopView(%s)', assistant.constructor)
    // log(assistant);
    if (!params._pickerAssistant) {
        params._pickerAssistant = new PickerAssistant(params); // , assistant.controller.stageController);
	params._pickerAssistant.currentView;
    }
    params._pickerAssistant.initTopView(assistant);
};

