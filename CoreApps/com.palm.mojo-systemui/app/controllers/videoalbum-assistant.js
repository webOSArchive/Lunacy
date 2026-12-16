/* Copyright 2009 Palm, Inc.  All rights reserved. */

VideoalbumAssistant = Foundations.Class.create({
	
	initialize: function(params) {
		Mojo.Log.info("INIT VIDEOALBUM");
		PickerAssistant.initTopView(this, params);
		this.albumParams = params.params;
		this.hideLoadedVideos = false;
		if (params.params.maxVideoSize && params.params.tempVideoFilePath) {
			this.hideLoadedVideos = true;
		}
	},
	
	setup: function() {
		this.subscribeForVideoCount();
		
		this.controller.get('video_button').observe(Mojo.Event.tap,this.launchVideoRecording.bindAsEventListener(this));
		this.controller.get('videoroll').observe(Mojo.Event.tap, this.handleSelection.bindAsEventListener(this));
		this.controller.get('loaded').observe(Mojo.Event.tap, this.handleSelection.bindAsEventListener(this));
		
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
	
	activate: function(params) {
		
		if (!params || !params.returnValue)
		{
			this.pickerAssistant.setNewImageCaptured(false);
			return;
		}
		
		//launch the video roll list view.
		this.showVideoAlbum(true);
		
	},
	
	subscribeForVideoCount: function(){	
		var options = {
			limit: 1,
			watch: true,
			count: true
		};

		if (this.videoCountRequest){
			this.videoCountRequest.cancel();
		}		
		this.videoCountRequest = this.pickerAssistant.videoLibrary.MojoDBService.listVideos(this.controller, options, [], function(response){
			if(response.fired){
				this.subscribeForVideoCount();
			} else {
				var newCount = response.count;
				if (newCount !== this.videoCount) {
					this.videoCount = newCount;
					this.getCapturedVideoList();
				}
			}
		}.bind(this));
	},
	
	getCapturedVideoList: function() {
		var options = {limit:3, count:true};
		var where = this.pickerAssistant.videoLibrary.MojoDBService.capturedWhere(true);
				
		if (this.capturedVideoCountRequest){
			this.capturedVideoCountRequest.cancel();
		}
		
		this.capturedVideoCountRequest = this.pickerAssistant.videoLibrary.MojoDBService.listVideos(this.controller, options, where,
			function(response){
				
				if (response.count && response.count > 0){
					this.controller.get('videoroll').show();
					this.controller.get("capturedvideocount").innerHTML = response.count;	
					this.emptyCapturedVideo = false;
					this.capturedVideoArray = response.results;
					this.populateThumbEntries("videoroll");
				}
				else {
					this.controller.get('videoroll').hide();
					this.controller.get("capturedvideocount").innerHTML = 0;	
					this.emptyCapturedVideo = true;
				}
				if(this.hideLoadedVideos) {
					this.emptyLoadedVideo = true;
					this.showEmptyVideoScene();
				}
				else
					this.getLoadedVideoList();	
			}.bind(this));
	},
	
	getLoadedVideoList: function() {
		var options = {limit:3, count:true};
		var where = this.pickerAssistant.videoLibrary.MojoDBService.capturedWhere(false);
		
		if (this.loadedVideoCountRequest){
			this.loadedVideoCountRequest.cancel();
		}
		
		this.loadedVideoCountRequest = this.pickerAssistant.videoLibrary.MojoDBService.listVideos(this.controller, options, where,
			function(response){
				if (response.count && response.count > 0){
					this.controller.get('loaded').show();
					this.controller.get("loadedvideocount").innerHTML = response.count;	
					this.emptyLoadedVideo = false;
					this.loadedVideoArray = response.results;
					this.populateThumbEntries("loaded");
				}
				else {
					this.controller.get('loaded').hide();
					this.controller.get("loadedvideocount").innerHTML = 0;	
					this.emptyLoadedVideo = true;
				}
				this.showEmptyVideoScene();	
			}.bind(this));
	},
	
	showEmptyVideoScene: function() {
		if(this.emptyCapturedVideo && this.emptyLoadedVideo)
			this.controller.get('video-empty-div').style.display = 'block';
		else 
			this.controller.get('video-empty-div').style.display = 'none';
	},
	
	populateThumbEntries: function(baseId){
		
		var mainDiv = this.controller.get(baseId);
		var leftDiv = this.controller.get(baseId +'-thumb-left');
		var centerDiv = this.controller.get(baseId + '-thumb-center');
		var rightDiv = this.controller.get(baseId + '-thumb-right');
		var countContainerDiv = this.controller.get(baseId + "-countcontainer");
		
		this.displayRandomAlbumArt(this.controller, baseId, this.THUMB_WIDTH, this.THUMB_HEIGHT, leftDiv,  
			centerDiv,	rightDiv, function(count){
				if (count > 0){
					mainDiv.style.display = "block";
					
    				if (count == 1) {
    				    mainDiv.addClassName("one");
						countContainerDiv.style.display = "none";
    				} else if (count == 2) {
                        mainDiv.addClassName("two");
						countContainerDiv.style.display = "block";
    				} else {
    				    mainDiv.addClassName("three");
						countContainerDiv.style.display = "block";
    				}
				}
			});
	},
	
	displayRandomAlbumArt: function(controller, baseId, width, height, leftDiv, centerDiv, rightDiv, callback){
		this.fetchVideoThumbs(controller, baseId, 3, width, height, function(artArray, totalNumVideos){
			this.showVideoThumbs(artArray, leftDiv, centerDiv, rightDiv, totalNumVideos, callback); 
		}.bind(this));			
	},
	
	fetchVideoThumbs: function(controller, baseId, limit, width, height, callback){
		
		if(baseId === "loaded") 
			videoArr = this.loadedVideoArray;
		else
			videoArr = this.capturedVideoArray;
				
		var artArray = [];
		var i;
		for (i = 0; i < limit && i< videoArr.length; i++){
			if(videoArr[i].thumbnails.length > 0 && videoArr[i].thumbnails[0].data)
				artArray[i] =  this.pickerAssistant.videoLibrary.Util.videoThumbUrlFormatter(videoArr[i].thumbnails[0].data);
			else
				artArray[i] =  "images/thumb-video.png";
		}
		callback(artArray, videoArr.size());
	
	},

	showVideoThumbs: function(artArray, leftDiv, centerDiv, rightDiv, totalNumVideos, callback) {
		var numItems = artArray.length;
		var image;

		var renderDiv = function(div, imgSrc) {
			if(div) {
				div.down('img').src = imgSrc;
				div.style.display = 'block';
			} else {
				div.style.display = 'none';
			}
		};
		
		var renderListenerDiv = function(div, imgSrc) {
			if(div) {
				var doneFunc = function () {
					image.onload = null;
					image.onerror = null;
					image.onabort = null;
					image.onchange = null;

					if (callback) {
						callback(totalNumVideos);
					}
				};

				image = div.down('img');
				image.src = imgSrc;

				image.onload = doneFunc;
				image.onerror = doneFunc;
				image.onabort = doneFunc;
				image.onchange = doneFunc;								

				if(image.complete){
					doneFunc();
				}

				div.style.display = 'block';
			} else {
				if(callback) {
					callback(totalNumVideos);
				}
			}
		};

		if(numItems >= 3) {
			renderDiv(rightDiv, artArray[2]);
			renderDiv(centerDiv, artArray[1]);
			renderListenerDiv(leftDiv, artArray[0]);
		} else if(numItems == 2) {
			renderDiv(rightDiv, artArray[1]);
			renderListenerDiv(centerDiv, artArray[0]);
		} else if(numItems == 1) {
			renderListenerDiv(rightDiv, artArray[0]);
		}

	},
	
	videoThumbUrlFormatter: function(artUrl){
		return artUrl ? this.pickerAssistant.extractfsPrefix + artUrl + ":75" + ":64" + ":4" : "images/thumb-video.png";
	},
	
	handleSelection: function(event){
		var targetRow = this.controller.get(event.target);
		if (!targetRow.hasClassName('palm-row')) {
		  targetRow = this.controller.get(event.target).up('div.palm-row')
		}
		if (targetRow) {
			var id = targetRow.id;
			var query = {};

			switch (id){
				case "loaded":
					this.showVideoAlbum(false);			
					break;
				case "videoroll":
					this.showVideoAlbum(true);
					break;
				default:
					Mojo.Log.error ("unknown list item selected");
					break;
			}
		}
	},
	
	showVideoAlbum: function(captured) {
		var scene = PickerAssistant.getScene('video');
		this.pickerAssistant.getStageController().pushScene('video',
		{
			pickerAssistant: this.pickerAssistant,
			captured:captured,
			params: this.albumParams
		});
	},
	
	launchVideoRecording: function(event) {
		this.pickerAssistant.setNewImageCaptured(true);
		this.pickerAssistant.getStageController().pushScene(
			{ appId :'com.palm.app.camera', name: 'capture' },
			{ sublaunch : true, mode: 'video'});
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
	},
	
	THUMB_WIDTH: 85,
	THUMB_HEIGHT: 65,
	emptyCapturedVideo: false,
	emptyLoadedVideo: false,
	capturedVideoArray: [],
	loadedVideoArray: []
	
});
