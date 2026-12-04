/* Copyright 2009 Palm, Inc.  All rights reserved. */

VideoAssistant = Foundations.Class.create({

    initialize: function(params){
        //PickerAssistant.initTopView(this, params);
		params.pickerAssistant.initView(this);
				
		if(params.params.maxVideoSize && params.params.tempVideoFilePath) {
			this.checkAndEditVideo = true;
			this.mmsMaxVideoSize = params.params.maxVideoSize;
			this.tempVideoFilePath = params.params.tempVideoFilePath;
			//Calculate the MAX Duration that can be sent via MMS based on the SIZE limit and MIN BIT RATE(200Kbps)
			this.mmsTranscodedDuration = parseInt(this.mmsMaxVideoSize/this.MINBITRATEINBYTES);
		}
		else
			this.checkAndEditVideo = false;
		
		if(params.captured)
			this.capturedOnly = true;
		else 
			this.capturedOnly = false;
    },
    
    setup: function(){
        Mojo.Log.info("BrowserAssistant#setup");

        this.pickerAssistant.setupMenu(this);
        
		var self = this;
		var params = {
			kind: "com.palm.media.video.file:1",
			makeWhere : function(filterString){
					var whereList = self.pickerAssistant.videoLibrary.MojoDBService.capturedWhere(self.capturedOnly);
					if(filterString){
						whereList.push({ prop: "searchKey", op: "?", val: filterString, collate: "primary" });
					}
					return whereList;
			},
			watch: true,
			orderBy: self.capturedOnly ? "createdTime" : "title",
			desc: self.capturedOnly
		};
		var MojoDBAssistant = new Mojo.DataSource.TypedownDBDataSourceAssistant(params);
		
		var listParams = {
			templates: {
				item: 'video/entry',
			},
			itemsPerSegment: 25,
			uniquenessProperty: "_id",
			dataSource: new Mojo.DataSource(MojoDBAssistant),
			swipeDelete: { autoConfirm: false },
			decorator: this.decorator.bind(this)
		};

		this.controller.setupWidget('videoslist', listParams);
        this.controller.listen('videoslist', Mojo.Event.listTap, this.handleSelection.bindAsEventListener(this));
		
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
    
    cleanup: function(){

    },
	
	decorator: function(item) {
		
		item.HIGHLIGHT = 'x-mojo-touch-feedback="momentary"';
		item.transcodeRequired = false;
		item.videoPictureUrlFormatted = this.videoPictureUrlFormatter(item);
		item.videoNameFormatted = this.videoNameFormatter(item);
		item.videoDurationFormatted = this.videoDurationFormatter(item.duration);
		item.videoSizeFormatted = Formatter.formatSize(item.size);
			
		if (this.checkAndEditVideo) {	
			//Check the video size first to see if it fits without trim or transcoding.
			if (item.size > this.mmsMaxVideoSize) {
				//Trim and Transcoding are allowed only for captured videos.
				if (this.capturedOnly) {
					item.transcodeRequired = true;
					//Check to see if it fits if transcoded
					if (item.duration <= this.mmsTranscodedDuration) {
    					item.NoMessageRow = "no-message";
    					item.mmslimit = true;
					}
					else {
						item.status = $L("Trim and send");
						item.mmslimit = false;
					}
				}
				else {
					//This is loaded video. Editing or Transcoding is not allowed. So, disable the row.
					item.DisableRow = "disabled";
                    item.status = $L("Too big to send");
					item.HIGHLIGHT = "";
					item.mmslimit = false;
				}
			}
			else {
				item.NoMessageRow = "no-message";
				item.mmslimit = true;
			}
		}
		return item;
	},
    
	videoPictureUrlFormatter: function(artUrl){
		var result;

		if (artUrl.thumbnails[0])
			result = this.pickerAssistant.extractfsPrefix +
				artUrl.thumbnails[0].data + ":75" + ":64" + ":3";
		else
			result = "images/thumb-video.png";	

		return result;
	},
	
	/** 
	 * Also used in the videos app, if you change this, change it there as well.
	 */
	videoNameFormatter: function(videoItem){
		var formattedName;
		var videoName = videoItem.title;
		if(!videoName)
			return null;
			
		
		var filename = null;
		var slashIndex = videoItem.path.lastIndexOf("/");
		if (slashIndex == -1)
			filename = videoItem.path.lastIndexOf("\\");
		if (slashIndex != -1)
			filename = videoItem.path.substr(slashIndex+1);

		if (filename === videoName){
			// videoName is the filename, remove the extension
			var dotPos = videoName.lastIndexOf("."); 
			if (dotPos != -1){
				formattedName = videoName.substring(0, dotPos);
				videoItem.ext = videoName.substring(dotPos+1);
			}
			else
				formattedName = videoName;
		} else{
			// otherwise leave it as is
			formattedName = videoName;
		}
	
		return formattedName;
		
	},
	
	
	/* 
	 * Comes from the video app.
	 */
	videoDurationFormatter: function(duration){
		var remainingTime = duration;
		var hours = Math.floor(remainingTime / 3600);
		remainingTime = remainingTime - (hours * 3600);
		
		var minutes = Math.floor(remainingTime / 60); 
		remainingTime = remainingTime - (minutes * 60);
		
		var seconds = remainingTime;
		
		var formattedString = "";
		
		// Ahh, localization
		
		// this looks funny, but leaving it in case HI goes back to wanting seperate strings
		var hourSingle = $L(" hr");
		var hourPlural = $L(" hr");
		var minSingle = $L(" min");
		var minPlural = $L(" min");
		var secSingle = $L(" sec");
		var secPlural = $L(" sec");
		
		if (hours == 1)
			formattedString += hours + hourSingle + " ";
		else if (hours > 1)
			formattedString += hours + hourPlural + " ";
			
		if (minutes ==  1)
			formattedString += minutes + minSingle + " ";
		else if (minutes > 1)
			formattedString += minutes + minPlural + " ";
			
		if (hours == 0){
			if (seconds == 1)
				formattedString += seconds + secSingle;
			else
				formattedString += seconds + secPlural;
		}
			
		return formattedString;
	},
	
	_zeroPad: function(num){
		if (num >= 10)
			return num;
		else
			return "0" + num;
	},

    handleSelection: function(event){
        Mojo.Log.info("BrowserAssistant#handleSelection");
        var targetRow = event.originalEvent.target;


		if (targetRow.hasClassName('video-artwork-frame')) {
			targetRow = event.item;
			if(targetRow.DisableRow && targetRow.DisableRow == "disabled")
				return;
			else 
				this.playVideo (event.item);
        }else{
			targetRow = event.item;				
	
			var file = {};
			file.fullPath = targetRow.path;
			file.iconPath = (targetRow.videoPictureUrlFormatted == "images/thumb-video.png") ? "": targetRow.videoPictureUrlFormatted;
			file.attachmentType = "video";
			file.size = targetRow.size;
			file.isTmpVideoFile = false;
			
			if (this.checkAndEditVideo) {
				if(targetRow.transcodeRequired && targetRow.mmslimit) {
					//It can fit to the limit if transcode is done.
					var parameters = {
							inFile: targetRow.path,
							outFile: this.tempVideoFilePath + ".mp4",
							clipLength: -1, // hard-code to -1 to allow full video length.
							startOffset: 0,
							maxOutputSize: this.mmsMaxVideoSize //In Bytes
						};
					file.transcodeParams = parameters;
					this.pickerAssistant.select(file);
				}
				else if(targetRow.transcodeRequired && !targetRow.mmslimit && this.capturedOnly) {
					//Trim and send.
					this.videoBeingEdited = targetRow;
					this.editVideo(targetRow);
				}
				else if(!targetRow.transcodeRequired && targetRow.mmslimit) {
					//No Transcode is needed. 
					this.pickerAssistant.select(file);
				}
				else {
					Mojo.Log.error("SystemUI - video attachment with the size limit checking - Did you miss this case? ");
				}
			}
			else {
				this.pickerAssistant.select(file);
			}
        }
    },
	
	playVideo: function(video){
		
		var params = {};
		params.target = video.path;
		params.title = video.videoNameFormatted;
		params.thumbUrl = (video.thumbnails.length > 0) ? video.thumbnails[0].data : "";
		params.initialPos = 0;
		params.videoID = undefined;
		params.isNewCard = false;
		
		this.pickerAssistant.videoLibrary.Push(this.controller.stageController, this.pickerAssistant.videoLibrary.Nowplaying, params);	

	},
	
	editVideo: function(video) {
		var params = {
   			 target: video.path,
   			 title: video.videoNameFormatted,
    		 thumbUrl: video.thumbnails[0].data,
   			 popAfterEdit: true,
   			 callback: this.videoEditComplete.bind(this),
    		 sizeLimit: this.mmsMaxVideoSize,
    		 destination: this.tempVideoFilePath,
			 transcode: video.transcodeRequired
		};
		this.pickerAssistant.videoLibrary.Push(this.controller.stageController, this.pickerAssistant.videoLibrary.Videoeditor, params);
	},
	
	videoEditComplete: function(params) {
		var file = {};
		file.fullPath = this.videoBeingEdited.path;
		file.iconPath = (this.videoBeingEdited.videoPictureUrlFormatted == "images/thumb-video.png") ? "": this.videoBeingEdited.videoPictureUrlFormatted;
		file.attachmentType = "video";
		file.size = this.videoBeingEdited.size;
		file.isTmpVideoFile = false;
		file.transcodeParams = params;
		this.pickerAssistant.select(file);
	},
	
	handleTranscodeResponse: function(payload) {
		this.transcodingReq.cancel();
		this.transcodingReq = undefined;
		this.pickerAssistant.removeSpinnerUI();
		if(payload.returnValue) {
			var file = {};
			file.fullPath = this.tempVideoFilePath+".mp4";
			file.iconPath = this.videoBeingEdited.videoPictureUrlFormatted;
			file.size = this.videoBeingEdited.size;
			file.isTmpVideoFile = true;
			this.pickerAssistant.select(file);
		}
		else {
			this.controller.showAlertDialog({
			onChoose : function(value) {},
			message: $L('Unable to compress video!'),
			choices:
				[{
					label: $L('Close'),
					type: "dismiss",
					value: 'dismissed'
				}]
			});
		}
	},
	
    
    handleCommand: function(event){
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
		else if (this.pickerAssistant.handleCommonCommands(event, this)) {
            return;
        }
    },
	
	MINBITRATEINBYTES:25600
    
});
