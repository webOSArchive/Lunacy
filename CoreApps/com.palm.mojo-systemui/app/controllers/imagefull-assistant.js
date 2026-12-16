/* Copyright 2009 Palm, Inc.  All rights reserved. */


ImagefullAssistant = Foundations.Class.create
({
	initialize: function(params)
	{
		params.pickerAssistant.initView(this);
		this.albumID = params.albumID;
		this.albumName = params.albumName;
		this.imageID = params.imageID;
		this.albumFilter = params.albumFilter;
		this.imageIndex = params.imageIndex;
		this.singlePath = params.path;
		this.resizeHandler = this._handleWindowResize.bind(this);
		
		this.convertBMP = params.pickerAssistant.params.convertBMP || undefined;
	},
	
	setup: function()
	{
		this.flipviewElement =
				this.controller.get('image_flipview_full');
		this.flipviewElement.style.height =
				this.controller.window.innerHeight + "px";
		this.flipviewElement.style.width =
				this.controller.window.innerWidth + "px";
		var extractfsParams = this.resizeMethod || "720:480:3";
		
		if (this.singlePath)
		{
			this.flipviewModel =
				new SingleFlipViewModel(
					this.singlePath,
					this.providedUrl.bind(this, "center"),
					this.providedUrl.bind(this, "left"),
					this.providedUrl.bind(this, "right"));
		}
		else
		{
			throw new Error("Local flip view doesnt work.");
		}

		this.flipviewModel.pickerAssistant = this.pickerAssistant;
		
		this.acceptElement = this.controller.get('attach_button');
		
		// Ugly button text update
		this.acceptElement.innerHTML =
			this.pickerAssistant.getActionName() +
			'<div class="palm-filepicker-' +
			this.pickerAssistant.getActionType() +
			'-icon"></div>';
		
		this.controller.setupWidget('image_flipview_full',
		{ extractfsParams : extractfsParams },
		{
			onLeftFunction: this.wentLeft.bind(this),
			onRightFunction: this.wentRight.bind(this)
		});

		Mojo.Event.listen(this.controller.window, 'resize',
					this.resizeHandler, false);

		this.acceptElement.observe(Mojo.Event.tap,
				this.handleAccept.bindAsEventListener(this));
		this.flipviewElement.observe(
				Mojo.Event.imageViewChanged,
				this.flipViewChanged.bind(this));
		
		this.cmdMenuModel = {
			      items: [
			              {
			            	  label: $L('Back'),
			            	  command: 'backkey'
			              }
			              ]
		};	    
		this.controller.setupWidget(Mojo.Menu.commandMenu, undefined, this.cmdMenuModel);
		this.pickerAssistant.setupMenu(this);
	},

	aboutToActivate : function(callback)
	{
		Mojo.Log.info("Setting orentation: free");
		this.controller.stageController.setWindowOrientation("free");
	},

	activate : function()
	{
		if (!this.firstJump)
		{
			this.flipviewModel.jumpTo(this.imageIndex);
			this.firstJump = true;
		}
	},

	deactivate : function()
	{
		//this.controller.stageController.setWindowOrientation("up");
	},

	providedUrl : function(which, url, thumbUrl)
	{
		Mojo.Log.info("Provided %s :: %s", which, url);
		switch (which)
		{
		case "left":
			this.flipviewElement.mojo.leftUrlProvided(	
							url, thumbUrl);
			break;
		case "right":
			this.flipviewElement.mojo.rightUrlProvided(
							url, thumbUrl);
			break;
		case "center":
			this.flipviewElement.mojo.centerUrlProvided(
							url, thumbUrl);
			break;
		}
	},

	wentRight : function()
	{
		if (this.flipviewModel)
		{
			this.flipviewModel.goRight();
		}
	},

	wentLeft : function()
	{
		if (this.flipviewModel)
		{
			this.flipviewModel.goLeft();
		}
	},
	
	handleCommand : function(event)
	{
		if (event.type === Mojo.Event.command && event.command === 'backkey') {
  			Mojo.Event.send(this.controller.sceneElement, Mojo.Event.back);
  			return;
  		}
		else if (this.pickerAssistant.handleCommonCommands(event))
		{
			return;
		}
	},
	
	cleanup: function()
	{
		this.acceptElement.stopObserving(Mojo.Event.tap);
		this.flipviewElement.stopObserving(
					Mojo.Event.imageFlipViewChanged);
		Mojo.Event.stopListening(this.controller.window, 'resize',
					this.resizeHandler, false);

		if (this.flipviewModel)
		{
			this.flipviewModel.cleanup();
		}

		//this.controller.stageController.setWindowOrientation("up");
		this.pickerAssistant.setNewImageCaptured(false);
	},
	
	// Generic UI callbacks ====================================
	flipViewChanged: function(event)
	{
		if (event.error)
		{
			Mojo.Log.error("Failed to load image!", event.url);
			return;
		}

		this.currentUrl = event.url;
	},

	_handleWindowResize : function(event)
	{
		this.flipviewElement.mojo.manualSize(
					this.controller.window.innerWidth,
					this.controller.window.innerHeight);
	},	

	handleAccept : function(event)
	{
		if (!this.currentUrl)
		{
			Mojo.Log.info("Ignoring accept. Image not ready.");
			return;
		}

		var absolutePath = this.currentUrl.sub('file://', '');
		this.res =
		{
			fullPath: absolutePath,
			iconPath: this.pickerAssistant.extractfsPrefix +
					absolutePath + ":0:0:",
			attachmentType: 'image'
		};
		if (this.pickerAssistant.isMediaSynced(this.currentUrl)) {
			this.currentUrl = this.pickerAssistant.extractfsPrefix+encodeURIComponent(this.currentUrl)+":720:480:3";
			this.convertImage(this.currentUrl,this.convertedFullImage.bind(this));
		}
		else if(this.convertBMP && (this.hasExtension(this.currentUrl,".bmp") || this.hasExtension(this.currentUrl,".BMP"))) {
			this.res.iconPath = undefined;
			this.convertImage(this.currentUrl,this.convertedFullImage.bind(this));
		}
		else
			this.pickerAssistant.select(this.res);
	},
	
	hasExtension: function(url, extension) {
			return (url.lastIndexOf(extension) ===
				(url.length - extension.length));
	},
	
	/**
	 * Calling System Service to convert the image
	 */
	convertImage: function(url,callback) {
		this.controller.serviceRequest(
			'palm://com.palm.systemservice/', {
			method: 'wallpaper/convert',
			parameters: {
				source: url,
				destType: "jpg",
			},
			onSuccess: callback,
			onFailure: callback
		});
	},
	
	convertedFullImage: function(response) {
		
		if(response.returnValue && response.conversionResult) {
			this.res.fullPath = response.conversionResult.dest;
			this.res.displayName = $L("#{albumName} #{index}.jpg").interpolate({albumName: this.albumName,index: this.imageIndex + 1});
			this.pickerAssistant.select(this.res);
		}
		else {
			//Show an error dialog.
			Mojo.Log.error("SystemUI-FilePicker -- Error in Sys Service Image Convertion call "+ Object.toJSON(response));
			this.controller.showAlertDialog({
			onChoose : function(value) {this.controller.stageController.popScene();}.bind(this),
			message: $L('Unable to attach image!'),
			choices:
			[{
				label: $L('Close'),
				type: "dismiss",
				value: 'dismissed'
			}]
		});
		}
	},
});

