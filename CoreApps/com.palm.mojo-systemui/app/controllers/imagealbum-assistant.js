/* Copyright 2009 Palm, Inc.  All rights reserved. */

ImagealbumAssistant = Foundations.Class.create
({
	initialize : function(params)
	{
		Mojo.Log.info("INIT IMAGEALBUM");
		PickerAssistant.initTopView(this, params);

		this.listRenderWindow = 30;
		this.rowsPerScreen = 4;
		this.screensRendered = this.listRenderWindow /
						this.rowsPerScreen;
		this.pixelThreshold = (this.screensRendered * 480) / 3;
		this.rowCount = 0;
		
		try{
			this.photosLib = MojoLoader.require(
			{name: "photos", version: "1.0"}).photos;
		}catch(e) {
			
		}
		
		try{
			this.imagethumbnailLib = MojoLoader.require({
				name: "imagethumbnail",
				version: "1.0"
				}).imagethumbnail;	
			this.thumbnailGenerator = this.imagethumbnailLib.Generator({
										width: 63,
										height: 63,
										format: "bitmap",
										aspect: "outside"
										});
		}catch(e) {
			Mojo.Log.error("Unable to load thumbnail "+ e)
		}
	},

	setup : function()
	{
		Mojo.Log.info("setup IMAGEALBUM");
		this.thumbLoader = new ImageLoader(this.listRenderWindow * 3,
						this.controller.document);
		this.mainListElement = this.controller.get('albums_list');
		this.rotationCount = 0;
		
		var params = {
			kind: this.photosLib.Album.getKind(),
			makeWhere: function(filterString) {
					var requirements = [];
					if (filterString) {
						requirements.push({
							prop: "searchKey",
							op: "?",
							val: filterString,
							collate: "primary"
						});
					}
					return requirements;
			},
			watch: true,
			orderBy: "sortKey"
		};
		
		var MojoDBAssistant = new Mojo.DataSource.TypedownDBDataSourceAssistant(params);
		var that = this;
		function modelToResources(model) {
			var resources = [];
			model.thumbnails.forEach(function(thumb) {
				if (!that.photosLib.isThumbnailCacheWorthy(thumb)) {
					return;
				}
				resources.push({
					thumbnail: thumb,
					path: (thumb.cacheEntry &&
						thumb.cacheEntry.pathName) ||
							"about:blank"
				});
			});
			return resources;
		}
		
		function determineSrc(thumb) {
		if (that.photosLib.isThumbnailCacheWorthy(thumb)) {
			thumb.src = (
				thumb.cacheEntry && 
					thumb.cacheEntry.pathName) ||
				"about:blank";
		} else {
			thumb.src = that.thumbnailGenerator.getDisplayURI(thumb);
		}
		}
		
		var getItemsToRenderOriginal = MojoDBAssistant.getItemsToRender;
		MojoDBAssistant.getItemsToRender = function(response, callback) {
		return getItemsToRenderOriginal.apply(
			MojoDBAssistant, [response, function(albums) {
			albums.forEach(function(album, i) {
				album.rowCount = i;
				album.angle = (album.rowCount % 3);
				album.thumbnails.reverse();
				album.name = $L(album.name);
				album.thumbnails.forEach(determineSrc);
				var previewLimit = album.thumbnails.length;
				album.thumbTwoDisplay = 
					(previewLimit === 1 ? "none" : "block");
				album.thumbThreeDisplay = 
					(previewLimit < 3 ? "none" : "block");
				album.countDisplay =
					(previewLimit > 2 ? "block" : "none");
			});
			callback(albums);
		}]);
	};
		
		
		
		var listParams = {
			templates: {
				item: 'imagealbum/entry',
				empty: 'imagealbum/album-empty'
			},
			uniquenessProperty: "_id",
			itemsPerSegment: 25,
			dataSource: new Mojo.DataSource(MojoDBAssistant),
			swipeDelete: false,
			asyncDecorator: this.photosLib.MediaCacheDecorator(
				63,
				63,
				"outside",
				this.controller.document,
				modelToResources)
		};

		this.controller.setupWidget('albums_list', listParams);

		this.cameraButtonElement = this.controller.get('camera_button');

		this.mainListElement.observe(
			Mojo.Event.listTap,
			this.handleSelection.bindAsEventListener(this));

		this.cameraButtonElement.observe(
			Mojo.Event.tap,
			this.handleNewPicture.bindAsEventListener(this));
		this.cameraButtonElement.hide();

		Photos.Common.setupScroller(this, this.mainListElement);
		this.pickerAssistant.setupMenu(this);
		
		this.cmdMenuModel = {
			      items: [
			              {
			            	  label: $L('Back'),
			            	  command: 'backkey'
			              }
			              ]
		};	    
		this.controller.setupWidget(Mojo.Menu.commandMenu, undefined, this.cmdMenuModel);
		
		var appMenuModel = {
	        visible: true,
	        items: [Mojo.Menu.editItem,Mojo.Menu.helpItem]
	        };
		this.controller.setupWidget(Mojo.Menu.appMenu, {omitDefaultItems:true}, appMenuModel);
	},

	// BEGIN IMAGEALBUM DUPE =============================
	activate : function(params)
	{
		this.thumbLoader.resume();

		if (!params || !params.returnValue || !params.filename)
		{
			this.pickerAssistant.setNewImageCaptured(false);
			return;
		}

		if (this.pickerAssistant.params.crop)
		{
			Mojo.Log.info("new crop with path:", params.filename);
			var scene = PickerAssistant.getScene('imagefullcrop');
			this.pickerAssistant.getStageController().pushScene(
			scene,
			{
				pickerAssistant: this.pickerAssistant,
				path: params.filename
			});
		}
		else
		{
			Mojo.Log.info("new pic with path:", params.filename);
			var scene = PickerAssistant.getScene('imagefull');
			this.pickerAssistant.getStageController().pushScene(
			scene,
			{
				pickerAssistant: this.pickerAssistant,
				path : params.filename
			});
		}

	},

	deactivate : function()
	{
	},

	rowRendered : function(album)
	{
		album.angle = (this.rowCount % 3);
		
		album.thumbnails.reverse();
		album.thumbnails.forEach(this.determineSrc, this);
		var previewLimit = album.thumbnails.length;
		album.thumbnailsLength = previewLimit;
		album.thumbTwoDisplay = 
			(previewLimit === 1 ? "none" : "block");
		album.thumbThreeDisplay = 
			(previewLimit < 3 ? "none" : "block");
		album.countDisplay =
			(previewLimit > 2 ? "block" : "none");
		this.rowCount++;
	},
	
	handleSelection : function(event)
	{
		var album = event.item;
		var libraries = MojoLoader.require(
			{name: "photos", version: "1.0"},
			{name: "metascene.base", version: "1.0"},
			{name: "metascene.photos.thumbs", version: "1.0"}
		);

		// debating between this and a local instantiation
		libraries["metascene.base"].Push(
			this.controller.stageController,
			libraries["metascene.photos.thumbs"], {
				model: LocalThumbsModel(album, this.pickerAssistant)
		});
		//model: new LocalThumbsModel(album, this.pickerAssistant)
	},

	scanState : function(show)
	{
	},
	
	cleanup : function()
	{

		this.mainListElement.stopObserving(Mojo.Event.listTap);
		this.cameraButtonElement.stopObserving(Mojo.Event.tap);
		Photos.Common.cleanupScroller(this);
	},

	handleNewPicture : function(event)
	{
		this.pickerAssistant.setNewImageCaptured(true);
		this.pickerAssistant.getStageController().pushScene(
			{ appId :'com.palm.app.camera', name: 'capture' },
			{ sublaunch : true });
	},

	handleCommand : function(event)
	{
		if (event.type === Mojo.Event.command && event.command === 'backkey') {
  			Mojo.Event.send(this.controller.sceneElement, Mojo.Event.back);
  			return;
  		}
		else if (event.type === Mojo.Event.commandEnable) {
			switch (event.command) {
				case Mojo.Menu.copyCmd:
				case Mojo.Menu.cutCmd:
				case Mojo.Menu.pasteCmd:
					event.preventDefault();
					break;
				case Mojo.Menu.helpCmd:
					if(this.pickerAssistant.params._hasCommandCallback)
						event.stopPropagation();
					else
						event.preventDefault();
					break;
				default:
					break;
			}
		}
		else if(this.pickerAssistant.handleCommonCommands(event, this))
		{
			return;
		}
	}
});

